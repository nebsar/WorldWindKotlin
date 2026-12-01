package earth.worldwind.shape.annotation

import earth.worldwind.PickedObject
import earth.worldwind.draw.DrawableScreenTexture
import earth.worldwind.draw.DrawableShape
import earth.worldwind.geom.*
import earth.worldwind.globe.Globe
import earth.worldwind.render.Color
import earth.worldwind.render.RenderContext
import earth.worldwind.render.buffer.BufferObject
import earth.worldwind.render.program.BasicShaderProgram
import earth.worldwind.render.program.TriangleShaderProgram
import earth.worldwind.shape.PointMemo
import earth.worldwind.util.NumericArray
import earth.worldwind.util.kgl.GL_ARRAY_BUFFER
import earth.worldwind.util.kgl.GL_ELEMENT_ARRAY_BUFFER
import kotlin.jvm.JvmOverloads
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Represents an annotation attached to a geographic position on the globe.
 * Renders background box with rounded corners, border, solid triangle speech-balloon leader pointer,
 * text colors, background opacity, and text formatting as a unified high-performance texture.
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
    private val groundPoint = Vec3()
    private val screenPlacePoint = Vec3()
    private val offset = Vec2()
    private val unitSquareTransform = Matrix4()
    private val viewport = Viewport()
    private val vertexBufferKey = "annotation_vertex_${hashCode()}"
    private val elementBufferKey = "annotation_element_${hashCode()}"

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

        // 1. Draw solid triangle speech-balloon leader pointer if enabled
        if (activeAttrs.drawLeader) {
            pointMemo.geographicToCartesian(rc, position, AltitudeMode.CLAMP_TO_GROUND, groundPoint)
            if (rc.frustum.intersectsSegment(groundPoint, placePoint)) {
                val pool = rc.getDrawablePool(DrawableShape.KEY)
                val drawable = DrawableShape.obtain(pool)
                val drawState = drawable.drawState
                drawState.program = TriangleShaderProgram.get(rc)

                val v = Vec3(placePoint).subtract(groundPoint)
                val viewDir = Vec3(rc.cameraPoint).subtract(placePoint).normalize()
                val perp = Vec3(v).cross(viewDir).normalize()
                if (perp.magnitudeSquared < 1e-6) {
                    perp.copy(v).cross(Vec3(0.0, 1.0, 0.0)).normalize()
                }
                val halfWidth = (activeAttrs.leaderGapWidth * 0.5).coerceAtLeast(2.0)
                perp.multiply(halfWidth)

                val v1 = Vec3(v).add(perp)
                val v2 = Vec3(v).subtract(perp)

                val vertexArray = floatArrayOf(
                    0f, 0f, 0f,
                    v1.x.toFloat(), v1.y.toFloat(), v1.z.toFloat(),
                    v2.x.toFloat(), v2.y.toFloat(), v2.z.toFloat()
                )
                val elementArray = intArrayOf(0, 1, 2)

                drawState.vertexBuffer = rc.getBufferObject(vertexBufferKey) { BufferObject(GL_ARRAY_BUFFER, 0) }
                rc.offerGLBufferUpload(vertexBufferKey, 1) { NumericArray.Floats(vertexArray) }

                drawState.elementBuffer = rc.getBufferObject(elementBufferKey) { BufferObject(GL_ELEMENT_ARRAY_BUFFER, 0) }
                rc.offerGLBufferUpload(elementBufferKey, 1) { NumericArray.Ints(elementArray) }

                drawState.opacity = (opacity * rc.currentLayer.opacity).toFloat()
                drawState.vertexOrigin.copy(groundPoint)
                drawState.boundingCenter.copy(placePoint).add(groundPoint).multiply(0.5)
                drawState.boundingRadius = groundPoint.distanceTo(placePoint) * 0.5
                drawState.vertexStride = 3 * Float.SIZE_BYTES
                drawState.enableCullFace = false
                drawState.enableDepthTest = activeAttrs.isDepthTest
                drawState.prims[0].color.copy(activeAttrs.borderColor)
                drawState.prims[0].opacity = (opacity * rc.currentLayer.opacity).toFloat()
                drawState.primCount = 1

                rc.offerShapeDrawable(drawable, cameraDistanceSq)
            }
        }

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
            rc.offerScreenDrawable(drawable, if (isAlwaysOnTop) 0.0 else screenPlacePoint.z)
        }

        if (rc.isPickMode && rc.drawableCount != drawableCount) {
            rc.offerPickedObject(PickedObject.fromRenderable(pickedObjectId, this, rc.currentLayer))
        }
    }
}
