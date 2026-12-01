package earth.worldwind.shape.annotation

import earth.worldwind.PickedObject
import earth.worldwind.draw.DrawableScreenTexture
import earth.worldwind.geom.Matrix4
import earth.worldwind.geom.AltitudeMode
import earth.worldwind.geom.Position
import earth.worldwind.geom.Vec2
import earth.worldwind.geom.Viewport
import earth.worldwind.globe.Globe
import earth.worldwind.render.Color
import earth.worldwind.render.RenderContext
import earth.worldwind.render.program.BasicShaderProgram
import kotlin.jvm.JvmOverloads

/**
 * Represents an annotation positioned at fixed screen coordinates.
 */
open class ScreenAnnotation @JvmOverloads constructor(
    /**
     * The annotation's screen point.
     */
    var screenPoint: Vec2,
    text: String? = null,
    attributes: AnnotationAttributes = AnnotationAttributes()
) : Annotation(text, attributes) {
    override var altitudeMode = AltitudeMode.ABSOLUTE
    override val referencePosition = Position()
    override val isPointShape get() = false

    private val offset = Vec2()
    private val unitSquareTransform = Matrix4()
    private val viewport = Viewport()

    override fun moveTo(globe: Globe, position: Position) {}

    override fun doRender(rc: RenderContext) {
        val txt = text
        if (txt.isNullOrEmpty()) return

        if (isVisible?.invoke(this, rc, 0.0) == false) return

        val activeAttrs = if (isHighlighted && highlightAttributes != null) highlightAttributes!! else attributes
        activeAttributes = activeAttrs

        val drawableCount = rc.drawableCount
        val pickedObjectId = if (rc.isPickMode) rc.nextPickedObjectId() else 0

        val texture = rc.getText(txt, activeAttrs, true) ?: return

        val w = texture.width.toDouble()
        val h = texture.height.toDouble()
        val s = activeAttrs.scale * scale
        activeAttrs.textOffset.offsetForSize(w, h, offset)

        unitSquareTransform.setToIdentity()
        unitSquareTransform.setTranslation(
            screenPoint.x - offset.x * s,
            screenPoint.y - offset.y * s,
            0.0
        )
        unitSquareTransform.setScale(w * s, h * s, 1.0)

        unitSquareTransform.boundingRectForUnitSquare(viewport)
        if (rc.frustum.intersectsViewport(viewport)) {
            val pool = rc.getDrawablePool(DrawableScreenTexture.KEY)

            // 1. Render background box
            val bgDrawable = DrawableScreenTexture.obtain(pool)
            bgDrawable.program = rc.getShaderProgram { BasicShaderProgram() }
            bgDrawable.unitSquareTransform.copy(unitSquareTransform)
            bgDrawable.color.copy(activeAttrs.backgroundColor)
            bgDrawable.opacity = (opacity * rc.currentLayer.opacity).toFloat()
            bgDrawable.texture = null
            bgDrawable.enableDepthTest = false
            bgDrawable.enableDepthWrite = false
            rc.offerScreenDrawable(bgDrawable, 0.0)

            // 2. Render text texture
            val textDrawable = DrawableScreenTexture.obtain(pool)
            textDrawable.program = rc.getShaderProgram { BasicShaderProgram() }
            textDrawable.unitSquareTransform.copy(unitSquareTransform)
            textDrawable.color.copy(Color(1f, 1f, 1f, 1f))
            textDrawable.opacity = (opacity * rc.currentLayer.opacity).toFloat()
            textDrawable.texture = texture
            textDrawable.enableDepthTest = false
            textDrawable.enableDepthWrite = false
            rc.offerScreenDrawable(textDrawable, 0.0)
        }

        if (rc.isPickMode && rc.drawableCount != drawableCount) {
            rc.offerPickedObject(PickedObject.fromRenderable(pickedObjectId, this, rc.currentLayer))
        }
    }
}
