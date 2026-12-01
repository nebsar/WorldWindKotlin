package earth.worldwind.shape.annotation

import earth.worldwind.render.AbstractRenderable
import earth.worldwind.render.RenderContext
import earth.worldwind.shape.Highlightable
import earth.worldwind.shape.Movable

/**
 * Base class for [GlobeAnnotation] and [ScreenAnnotation].
 */
abstract class Annotation(
    /**
     * The text displayed by this annotation.
     */
    var text: String? = null,
    /**
     * The annotation's normal attributes.
     */
    var attributes: AnnotationAttributes = AnnotationAttributes()
) : AbstractRenderable(text), Highlightable, Movable {
    /**
     * The attributes to use when the annotation is highlighted.
     */
    var highlightAttributes: AnnotationAttributes? = null
    /**
     * Determines whether the normal or highlighted attributes should be used.
     */
    override var isHighlighted = false
    /**
     * Scales the annotation size.
     */
    var scale = 1.0
    /**
     * Opacity of the annotation.
     */
    var opacity = 1.0
    /**
     * Indicates whether this annotation has visual priority over other shapes in the scene.
     */
    var isAlwaysOnTop = false
    /**
     * Sets the eye altitude, in meters, above which this annotation is not displayed.
     */
    var visibilityThreshold = 0.0
    /**
     * Optional lambda to control current annotation visibility.
     */
    var isVisible: ((Annotation, RenderContext, Double) -> Boolean)? = null
    /**
     * The attributes identified for use during the current render pass.
     */
    protected lateinit var activeAttributes: AnnotationAttributes
}
