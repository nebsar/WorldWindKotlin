package earth.worldwind.formats.gltf

import earth.worldwind.PickedObject
import earth.worldwind.draw.DrawableCollada
import earth.worldwind.geom.*
import earth.worldwind.layer.shadow.ShadowMode
import earth.worldwind.geom.Angle.Companion.degrees
import earth.worldwind.geom.Angle.Companion.radians
import earth.worldwind.render.AbstractRenderable
import earth.worldwind.render.Color
import earth.worldwind.render.RenderContext
import earth.worldwind.render.buffer.BufferObject
import earth.worldwind.render.program.BasicTextureProgram
import earth.worldwind.util.NumericArray
import earth.worldwind.util.kgl.*
import kotlin.math.atan2
import kotlin.math.sqrt

internal class GltfEntity(
    val vertices: FloatArray,
    val normals: FloatArray?,
    val indicesShort: ShortArray?,
    val indicesInt: IntArray?,
    val color: Color,
    val worldMatrix: Matrix4,
    val normalMatrix: Matrix4
)

class GltfScene internal constructor(
    position: Position,
    private val entities: List<GltfEntity>
) : AbstractRenderable() {
    var position: Position = Position(position)
        set(value) { field.copy(value); invalidate() }
    var altitudeMode = AltitudeMode.ABSOLUTE
        set(value) { field = value; invalidate() }
    var heading = 0.0
        set(value) { field = value; invalidate() }
    var pitch = 0.0
        set(value) { field = value; invalidate() }
    var roll = 0.0
        set(value) { field = value; invalidate() }
    var scale = 1.0
        set(value) { field = value; invalidate() }

    /** True to keep the model [sizePixels] wide on screen at any distance; [scale] is then ignored. */
    var isKeepConstantSize = true
        set(value) { field = value; invalidate() }
    /** On-screen diameter of the model's bounding sphere, in screen pixels. */
    var sizePixels = 96.0
        set(value) { field = value; invalidate() }
    /**
     * Degrees of yaw that turn the model's authored nose to the front. The default 180 suits models that
     * face +Z, as the glTF spec says; use 0 for a nose along -Z, and 90 or -90 for one along X.
     */
    var modelYawOffset = 180.0
        set(value) { field = value; invalidate() }
    // Scale used for the current frame.
    private var frameScale = 1.0

    /**
     * Cast/receive selector for cascaded sun shadows. Default [ShadowMode.ENABLED] = scene
     * both casts and receives. Common opt-out: [ShadowMode.RECEIVE_ONLY] for HUD-style or
     * self-lit glTFs that look wrong projected onto the ground.
     */
    var shadowMode: ShadowMode = ShadowMode.ENABLED

    private val placePoint = Vec3()
    private val transformationMatrix = Matrix4()
    private val normalTransformMatrix = Matrix4()
    private val vboKey = Any()
    private val iboKey = Any()
    private val bufferVersion = 0
    private var transformValid = false
    // Local-space radius covering every vertex after worldMatrix; world radius = this × scale.
    // Rotations preserve magnitude, so heading/pitch/roll changes don't invalidate the cache.
    private var localBoundingRadius = -1.0
    private val boundingSphere = BoundingSphere()
    private val scratchVec = Vec3()

    private fun invalidate() { transformValid = false }

    /**
     * Moves/orients the model in one call, writing the fields directly (no property setters).
     * Safe to call every telemetry tick; the placement is rebuilt on the next frame.
     * [headingDeg]/[pitchDeg]/[rollDeg] are degrees.
     */
    fun updatePlacement(
        latitudeDeg: Double, longitudeDeg: Double, altitudeM: Double,
        headingDeg: Double = heading, pitchDeg: Double = pitch, rollDeg: Double = roll
    ) {
        position.latitude = latitudeDeg.degrees
        position.longitude = longitudeDeg.degrees
        position.altitude = altitudeM
        heading = headingDeg
        pitch = pitchDeg
        roll = rollDeg
        invalidate()
    }

    override fun doRender(rc: RenderContext) {
        rc.geographicToCartesian(position.latitude, position.longitude, position.altitude, altitudeMode, placePoint)
        // Bounding-sphere cull, not centerpoint cull: in pick mode the frustum is the pick rect
        // (typically 3x3 px), so a model's centerpoint usually falls outside even when its body
        // overlaps the pick.
        if (localBoundingRadius < 0) computeLocalBoundingRadius()
        val distance = rc.cameraPoint.distanceTo(placePoint)
        frameScale = if (isKeepConstantSize && localBoundingRadius > 0) {
            sizePixels * rc.pixelSizeAtDistance(distance) / (2 * localBoundingRadius)
        } else scale
        boundingSphere.center.copy(placePoint)
        // The 1 m floor only suits real-size models: a constant-size model can be smaller up close.
        boundingSphere.radius = (localBoundingRadius * frameScale).coerceAtLeast(if (isKeepConstantSize) 0.001 else 1.0)
        // Keep off-camera casters alive for the shadow depth pass - their shadows still
        // reach visible ground; the color draw is skipped via [DrawableCollada.isOccluderOnly].
        val cameraVisible = boundingSphere.intersectsFrustum(rc.frustum)
        val occluderOnly = !cameraVisible && shadowMode.castsShadows &&
                rc.intersectsShadowCasterRegion(boundingSphere.center, boundingSphere.radius)
        if (!cameraVisible && !occluderOnly) return

        val distanceSq = rc.cameraPoint.distanceToSquared(placePoint)

        // Rebuilt every frame (a handful of matrix ops) so the placement can never go stale,
        // e.g. when the position is updated continuously from telemetry.
        buildTransformationMatrix(rc)
        transformValid = true

        val program = BasicTextureProgram.get(rc)

        // VBO layout: [vertices0][vertices1]...[normals0][normals1]...
        var vertexFloatOffset = 0
        val entityVertexOffsets = IntArray(entities.size)
        for (i in entities.indices) {
            entityVertexOffsets[i] = vertexFloatOffset
            vertexFloatOffset += entities[i].vertices.size
        }
        val normalSectionStart = vertexFloatOffset
        var normalFloatOffset = 0
        val entityNormalOffsets = IntArray(entities.size) { -1 }
        for (i in entities.indices) {
            val n = entities[i].normals
            if (n != null && n.isNotEmpty()) {
                entityNormalOffsets[i] = normalSectionStart + normalFloatOffset
                normalFloatOffset += n.size
            }
        }
        val totalFloats = normalSectionStart + normalFloatOffset

        // IBO layout
        val is32Bit = entities.any { it.indicesInt != null }
        val indexSize = if (is32Bit) 4 else 2
        var indexByteOffset = 0
        val entityIndexOffsets = IntArray(entities.size) { -1 }
        for (i in entities.indices) {
            val e = entities[i]
            if (e.indicesShort != null || e.indicesInt != null) {
                entityIndexOffsets[i] = indexByteOffset
                indexByteOffset += (e.indicesInt?.size ?: e.indicesShort?.size ?: 0) * indexSize
            }
        }

        val vbo = rc.getBufferObject(vboKey) { BufferObject(GL_ARRAY_BUFFER, 0) }
        rc.offerGLBufferUpload(vboKey, bufferVersion) {
            val data = FloatArray(totalFloats)
            for (i in entities.indices) entities[i].vertices.copyInto(data, entityVertexOffsets[i])
            for (i in entities.indices) if (entityNormalOffsets[i] >= 0) entities[i].normals!!.copyInto(data, entityNormalOffsets[i])
            NumericArray.Floats(data)
        }

        var iboRef: BufferObject? = null
        if (indexByteOffset > 0) {
            iboRef = rc.getBufferObject(iboKey) { BufferObject(GL_ELEMENT_ARRAY_BUFFER, 0) }
            rc.offerGLBufferUpload(iboKey, bufferVersion) {
                if (is32Bit) {
                    val idxData = IntArray(entities.sumOf { it.indicesInt?.size ?: it.indicesShort?.size ?: 0 })
                    var pos = 0
                    for (e in entities) when {
                        e.indicesInt != null -> { e.indicesInt.copyInto(idxData, pos); pos += e.indicesInt.size }
                        e.indicesShort != null -> for (v in e.indicesShort) { idxData[pos++] = v.toInt() and 0xFFFF }
                    }
                    NumericArray.Ints(idxData)
                } else {
                    val idxData = ShortArray(entities.sumOf { it.indicesShort?.size ?: 0 })
                    var pos = 0
                    for (e in entities) e.indicesShort?.let { it.copyInto(idxData, pos); pos += it.size }
                    NumericArray.Shorts(idxData)
                }
            }
        }

        val drawable = DrawableCollada()
        drawable.program = program
        drawable.vertexBuffer = vbo
        drawable.indexBuffer = iboRef
        drawable.doubleSided = false
        drawable.shadowMode = shadowMode
        drawable.isOccluderOnly = occluderOnly
        drawable.layerOpacity = rc.currentLayer.opacity
        drawable.transformationMatrix.copy(transformationMatrix)
        drawable.normalTransformMatrix.copy(normalTransformMatrix)
        drawable.boundingCenter.copy(boundingSphere.center)
        drawable.boundingRadius = boundingSphere.radius

        var pickedObjectId = 0
        if (rc.isPickMode) {
            pickedObjectId = rc.nextPickedObjectId()
            PickedObject.identifierToUniqueColor(pickedObjectId, drawable.pickColor)
        }

        for (i in entities.indices) {
            val entity = entities[i]
            val es = DrawableCollada.EntityDrawState()
            es.vertexByteOffset = entityVertexOffsets[i] * 4

            if (entityNormalOffsets[i] >= 0) {
                es.hasNormals = true
                es.normalByteOffset = entityNormalOffsets[i] * 4
            }

            if (entityIndexOffsets[i] >= 0) {
                es.indexed = true
                es.indexByteOffset = entityIndexOffsets[i]
                es.indexCount = entity.indicesInt?.size ?: entity.indicesShort?.size ?: 0
                es.indexType = if (is32Bit) GL_UNSIGNED_INT else GL_UNSIGNED_SHORT
            } else {
                es.indexed = false
                es.vertexCount = entity.vertices.size / 3
            }

            es.color.copy(entity.color)
            es.opacity = entity.color.alpha

            es.nodeWorldMatrix.copy(entity.worldMatrix)
            es.nodeNormalMatrix.copy(entity.normalMatrix)
            es.useLocalTransforms = true
            drawable.entities.add(es)
        }

        val drawableCount = rc.drawableCount
        drawable.offer(rc, distanceSq)
        if (rc.isPickMode && rc.drawableCount != drawableCount) {
            rc.offerPickedObject(PickedObject.fromRenderable(pickedObjectId, this, rc.currentLayer))
        }
    }

    private fun computeLocalBoundingRadius() {
        var maxSquared = 0.0
        for (entity in entities) {
            val v = entity.vertices
            var i = 0
            while (i + 2 < v.size) {
                scratchVec.set(v[i].toDouble(), v[i + 1].toDouble(), v[i + 2].toDouble())
                scratchVec.multiplyByMatrix(entity.worldMatrix)
                val sq = scratchVec.x * scratchVec.x + scratchVec.y * scratchVec.y + scratchVec.z * scratchVec.z
                if (sq > maxSquared) maxSquared = sq
                i += 3
            }
        }
        localBoundingRadius = sqrt(maxSquared)
    }

    private fun buildTransformationMatrix(rc: RenderContext) {
        // Orient at the position on the globe, then take the translation from placePoint, which
        // rc.geographicToCartesian already resolved with [altitudeMode] (ABSOLUTE / RELATIVE_TO_GROUND /
        // CLAMP_TO_GROUND). Passing position.altitude straight to geographicToCartesianTransform
        // ignored altitudeMode entirely.
        rc.globe.geographicToCartesianTransform(position.latitude, position.longitude, 0.0, transformationMatrix)
        transformationMatrix.m[3] = placePoint.x
        transformationMatrix.m[7] = placePoint.y
        transformationMatrix.m[11] = placePoint.z
        // Aircraft attitude in the local East-North-Up frame (nose = +Y, right wing = +X, up = +Z):
        // heading is clockwise from north (negate: +Z rotation is counter-clockwise), pitch is
        // nose-up about +X, roll is right-wing-down about the nose (+Y).
        transformationMatrix.multiplyByRotation(0.0, 0.0, 1.0, -heading.degrees)
        transformationMatrix.multiplyByRotation(0.0, 1.0, 0.0, roll.degrees)
        transformationMatrix.multiplyByRotation(1.0, 0.0, 0.0, Angle.fromDegrees(pitch + 90.0))
        // Fixed model correction, applied innermost so it never mixes with the attitude above:
        // 1) yaw the model's authored nose direction onto north, 2) stand the glTF Y-up model up
        // into the Z-up local frame.
//        transformationMatrix.multiplyByRotation(0.0, 0.0, 1.0, modelYawOffset.degrees)
//        transformationMatrix.multiplyByRotation(1.0, 0.0, 0.0, 90.0.degrees)
        // Per-model nose correction, about the model's own up axis (Y).
        transformationMatrix.multiplyByRotation(0.0, 1.0, 0.0, modelYawOffset.degrees)
        transformationMatrix.multiplyByScale(frameScale, frameScale, frameScale)

        val rx = atan2(transformationMatrix.m[6], transformationMatrix.m[10]).radians
        val cosY = sqrt(transformationMatrix.m[6] * transformationMatrix.m[6] + transformationMatrix.m[10] * transformationMatrix.m[10])
        val ry = atan2(-transformationMatrix.m[2], cosY).radians
        val rz = atan2(transformationMatrix.m[1], transformationMatrix.m[0]).radians
        normalTransformMatrix.setToIdentity()
        normalTransformMatrix.multiplyByRotation(-1.0, 0.0, 0.0, rx)
        normalTransformMatrix.multiplyByRotation(0.0, -1.0, 0.0, ry)
        normalTransformMatrix.multiplyByRotation(0.0, 0.0, -1.0, rz)
    }
}