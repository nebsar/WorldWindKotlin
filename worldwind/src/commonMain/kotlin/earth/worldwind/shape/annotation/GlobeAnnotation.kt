package earth.worldwind.shape.annotation

import earth.worldwind.PickedObject
import earth.worldwind.draw.DrawableScreenTexture
import earth.worldwind.geom.*
import earth.worldwind.globe.Globe
import earth.worldwind.render.Color
import earth.worldwind.render.RenderContext
import earth.worldwind.render.program.BasicShaderProgram
import earth.worldwind.shape.PointMemo
import kotlin.jvm.JvmOverloads
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Represents an annotation attached to a geographic position on the globe.
 * Renders background box with rounded corners, border, speech-balloon leader pointer,
 * text colors, background opacity, and text formatting as a unified high-performance texture.
 * Rendered in the SHAPE group so UI overlays (compass, world map, view controls) appear on top.
 */
open class GlobeAnnotation @JvmOverloads constructor(
    position: Position,
    text: String? = null,
    attributes: AnnotationAttributes = AnnotationAttributes()
) : Annotation(text, attributes) {
    /**
     * The annotation's geographic position.
     */
    var position = Position(position)
        set(value) { field.copy(value) }
    /**
     * The annotation's altitude mode.
     */
    override var altitudeMode = AltitudeMode.ABSOLUTE
    override val referencePosition get() = position
    override val isPointShape get() = true

    protected val pointMemo = PointMemo()
    private val placePoint = Vec3()
    private val screenPlacePoint = Vec3()
    private val offset = Vec2()
    private val unitSquareTransform = Matrix4()
    private val viewport = Viewport()

    override fun moveTo(globe: Globe, position: Position) {
        this.position.copy(position)
    }

    override fun doRender(rc: RenderContext) {
        val processedText = processAnnotationText(text, attributes.textType)
        if (processedText.isNullOrEmpty() && attributes.imageSource == null && attributes.backgroundTextureSource == null) return

        if (rc.globe.projectionLimits?.contains(position) == false) return

        val effectiveAltitudeMode = if (rc.globe.is2D) AltitudeMode.CLAMP_TO_GROUND else altitudeMode
        pointMemo.geographicToCartesian(rc, position, effectiveAltitudeMode, placePoint)

        val cameraDistanceSq = if (isAlwaysOnTop) 0.0
        else if (rc.globe.is2D) rc.viewingDistance * rc.viewingDistance
        else rc.cameraPoint.distanceToSquared(placePoint)

        if (visibilityThreshold > 0.0 && cameraDistanceSq > visibilityThreshold * visibilityThreshold) return
        if (isVisible?.invoke(this, rc, sqrt(cameraDistanceSq)) == false) return

        val absTilt = abs(rc.camera.tilt.inDegrees)
        val screenDepthOffset = if (cameraDistanceSq < rc.horizonDistance * rc.horizonDistance && absTilt <= 90)
            (1 - absTilt / 90) * -0.03 else 0.0

        if (!rc.projectWithDepth(placePoint, screenDepthOffset, screenPlacePoint)) return

        val activeAttrs = if (isHighlighted && highlightAttributes != null) highlightAttributes!! else attributes
        activeAttributes = activeAttrs

        val drawableCount = rc.drawableCount
        val pickedObjectId = if (rc.isPickMode) rc.nextPickedObjectId() else 0

        val annotationTexture = rc.getAnnotation(processedText, activeAttrs, rc.frustum.containsPoint(placePoint)) ?: return

        val tw = annotationTexture.width.toDouble()
        val th = annotationTexture.height.toDouble()
        val s = activeAttrs.scale * scale
        activeAttrs.textOffset.offsetForSize(tw, th, offset)

        unitSquareTransform.setToIdentity()
        unitSquareTransform.setTranslation(
            screenPlacePoint.x - offset.x * s,
            screenPlacePoint.y - offset.y * s,
            screenPlacePoint.z
        )
        unitSquareTransform.setScale(tw * s, th * s, 1.0)

        unitSquareTransform.boundingRectForUnitSquare(viewport)
        if (rc.frustum.intersectsViewport(viewport)) {
            val pool = rc.getDrawablePool(DrawableScreenTexture.KEY)
            val drawable = DrawableScreenTexture.obtain(pool)
            drawable.program = rc.getShaderProgram { BasicShaderProgram() }
            drawable.unitSquareTransform.copy(unitSquareTransform)
            drawable.color.copy(Color(1f, 1f, 1f, 1f))
            drawable.opacity = (opacity * rc.currentLayer.opacity).toFloat()
            drawable.texture = annotationTexture
            drawable.enableDepthTest = activeAttrs.isDepthTest
            drawable.enableDepthWrite = false
            rc.offerShapeDrawable(drawable, cameraDistanceSq)
        }

        if (rc.isPickMode && rc.drawableCount != drawableCount) {
            rc.offerPickedObject(PickedObject.fromRenderable(pickedObjectId, this, rc.currentLayer))
        }
    }
}
