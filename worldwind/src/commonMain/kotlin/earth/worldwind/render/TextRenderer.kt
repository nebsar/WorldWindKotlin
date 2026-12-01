package earth.worldwind.render

import earth.worldwind.shape.TextAttributes
import earth.worldwind.shape.annotation.AnnotationAttributes

expect class TextRenderer(rc: RenderContext) {
    fun renderText(text: String?, attributes: TextAttributes): Texture?
    fun renderAnnotation(text: String?, attributes: AnnotationAttributes): Texture?
}
