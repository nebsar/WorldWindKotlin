package earth.worldwind.tutorials

import earth.worldwind.WorldWind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import java.io.File

/**
 * Exercises the in-place ArcGIS **SLPK** (I3S) loader on JVM. Point it at a local Scene Layer
 * Package via the `worldwind.slpk.path` system property (or edit [DEFAULT_PATH]).
 */
class SlpkTutorial(engine: WorldWind) : SlpkArchiveTutorial(
    engine = engine,
    scope = CoroutineScope(Dispatchers.Default),
    archivePathProvider = {
        System.getProperty("worldwind.slpk.path")?.takeIf { it.isNotBlank() } ?: DEFAULT_PATH
    }
) {
    companion object {
        /** Default lookup path; override with `-Dworldwind.slpk.path=…`. */
        private val DEFAULT_PATH = File(System.getProperty("user.home"), "slpk-sample.slpk").absolutePath
    }
}
