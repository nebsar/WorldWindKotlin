package earth.worldwind.shape.annotation

import earth.worldwind.geom.Offset
import earth.worldwind.render.Color
import earth.worldwind.render.Font
import earth.worldwind.render.image.ImageSource
import earth.worldwind.shape.TextAttributes

enum class AnnotationTextType {
    PLAIN,
    HTML
}

/**
 * Holds attributes applied to [Annotation] shapes, including background color, border, corner radius,
 * leader properties, offsets, text styling, background texture, and text type (Plain vs HTML).
 */
open class AnnotationAttributes protected constructor(
    font: Font,
    textColor: Color,
    textOffset: Offset,
    outlineColor: Color,
    outlineWidth: Float,
    isOutlineEnabled: Boolean,
    isDepthTest: Boolean,
    scale: Double,
    var backgroundColor: Color,
    var backgroundOpacity: Float,
    var borderColor: Color,
    var borderWidth: Float,
    var cornerRadius: Float,
    var drawLeader: Boolean,
    var leaderGapWidth: Float,
    var backgroundTextureSource: ImageSource?,
    var imageSource: ImageSource?,
    var imageScale: Double,
    var imageOffset: Offset,
    var textType: AnnotationTextType
) : TextAttributes(font, textColor, textOffset, outlineColor, outlineWidth, isOutlineEnabled, isDepthTest, scale) {

    constructor(): this(
        font = Font(),
        textColor = Color(1f, 1f, 1f, 1f),
        textOffset = Offset.center(),
        outlineColor = Color(0f, 0f, 0f, 1f),
        outlineWidth = 1f,
        isOutlineEnabled = false,
        isDepthTest = false,
        scale = 1.0,
        backgroundColor = Color(0f, 0f, 0f, 0.7f),
        backgroundOpacity = 0.7f,
        borderColor = Color(1f, 1f, 1f, 1f),
        borderWidth = 1f,
        cornerRadius = 5f,
        drawLeader = true,
        leaderGapWidth = 10f,
        backgroundTextureSource = null,
        imageSource = null,
        imageScale = 1.0,
        imageOffset = Offset.bottomLeft(),
        textType = AnnotationTextType.PLAIN
    )

    constructor(attributes: AnnotationAttributes): this(
        attributes.font,
        Color(attributes.textColor),
        Offset(attributes.textOffset),
        Color(attributes.outlineColor),
        attributes.outlineWidth,
        attributes.isOutlineEnabled,
        attributes.isDepthTest,
        attributes.scale,
        Color(attributes.backgroundColor),
        attributes.backgroundOpacity,
        Color(attributes.borderColor),
        attributes.borderWidth,
        attributes.cornerRadius,
        attributes.drawLeader,
        attributes.leaderGapWidth,
        attributes.backgroundTextureSource,
        attributes.imageSource,
        attributes.imageScale,
        Offset(attributes.imageOffset),
        attributes.textType
    )

    fun copy(attributes: AnnotationAttributes) = apply {
        super.copy(attributes)
        backgroundColor.copy(attributes.backgroundColor)
        backgroundOpacity = attributes.backgroundOpacity
        borderColor.copy(attributes.borderColor)
        borderWidth = attributes.borderWidth
        cornerRadius = attributes.cornerRadius
        drawLeader = attributes.drawLeader
        leaderGapWidth = attributes.leaderGapWidth
        backgroundTextureSource = attributes.backgroundTextureSource
        imageSource = attributes.imageSource
        imageScale = attributes.imageScale
        imageOffset.copy(attributes.imageOffset)
        textType = attributes.textType
    }
}

fun processAnnotationText(text: String?, textType: AnnotationTextType): String? {
    if (text.isNullOrEmpty()) return null
    return if (textType == AnnotationTextType.HTML) {
        text.replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("(?i)</p>"), "\n")
            .replace(Regex("<[^>]*>"), "")
            .trim()
    } else {
        text
    }
}
