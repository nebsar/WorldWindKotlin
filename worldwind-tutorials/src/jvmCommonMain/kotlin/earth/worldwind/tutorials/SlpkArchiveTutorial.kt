package earth.worldwind.tutorials

import earth.worldwind.WorldWind
import earth.worldwind.geom.AltitudeMode
import earth.worldwind.geom.Angle.Companion.degrees
import earth.worldwind.geom.LookAt
import earth.worldwind.geom.Position
import earth.worldwind.layer.ogc3d.SlpkLayer
import earth.worldwind.util.Logger
import earth.worldwind.util.Logger.logMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

/**
 * Renders an ArcGIS **SLPK** (I3S Scene Layer Package) in place from a local file.
 * [archivePathProvider] supplies the filesystem path through platform-specific channels
 * (classpath stream + temp file on JVM, assets/cache on Android). Node bytes are read
 * straight from the archive at render time — nothing is extracted.
 */
open class SlpkArchiveTutorial(
    engine: WorldWind,
    private val scope: CoroutineScope,
    private val archivePathProvider: suspend () -> String?,
) : AbstractTutorial(engine) {
    private var layer: SlpkLayer? = null
    private var job: Job? = null

    override val actions = arrayListOf(ACTION_FLY_TO)

    override fun start() {
        super.start()
        job = scope.launch {
            try {
                val file = archivePathProvider()?.let(::File)
                if (file == null || !file.isFile) {
                    logMessage(
                        Logger.WARN, "SlpkArchiveTutorial", "start",
                        "SLPK archive not available",
                    )
                    return@launch
                }
                val newLayer = withContext(Dispatchers.IO) {
                    SlpkLayer.open(file.absolutePath, displayName = file.name)
                }
                if (!isActive) { newLayer.shutdown(); return@launch }
                engine.layers.addLayer(newLayer)
                layer = newLayer
                WorldWind.requestRedraw()

                repeat(66) {
                    delay(300)
                    if (frameToDataset()) return@launch
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Logger.log(Logger.ERROR, "SLPK open failed", e)
            }
        }
    }

    override fun stop() {
        super.stop()
        job?.cancel()
        job = null
        layer?.let {
            engine.layers.removeLayer(it)
            it.shutdown()
        }
        layer = null
    }

    override fun runAction(actionName: String) {
        if (actionName == ACTION_FLY_TO) frameToDataset()
    }

    private fun frameToDataset(): Boolean {
        val sector = layer?.sector ?: return false
        val spanDeg = maxOf(
            sector.maxLatitude.inDegrees - sector.minLatitude.inDegrees,
            sector.maxLongitude.inDegrees - sector.minLongitude.inDegrees,
        )
        val range = (spanDeg * 111_320.0 * 1.2).coerceIn(1_500.0, 2_000_000.0)
        engine.cameraFromLookAt(
            LookAt(
                position = Position(sector.centroidLatitude, sector.centroidLongitude, 0.0),
                altitudeMode = AltitudeMode.ABSOLUTE,
                range = range,
                heading = 0.0.degrees,
                tilt = 55.0.degrees,
                roll = 0.0.degrees,
            )
        )
        WorldWind.requestRedraw()
        return true
    }

    companion object {
        private const val ACTION_FLY_TO = "Fly to SLPK"
    }
}
