package earth.worldwind.tutorials

import androidx.lifecycle.lifecycleScope
import earth.worldwind.WorldWindow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Renders an ArcGIS **SLPK** (I3S Scene Layer Package) in place on Android.
 * Checks for `slpk-sample.slpk` in the app cache directory.
 */
class SlpkArchiveFragment : BasicGlobeFragment() {
    private var tutorial: SlpkArchiveTutorial? = null

    override fun createWorldWindow(): WorldWindow = super.createWorldWindow().also { wwd ->
        val ctx = requireContext()
        SlpkArchiveTutorial(wwd.engine, lifecycleScope) {
            withContext(Dispatchers.IO) {
                File(ctx.cacheDir, "slpk-sample.slpk").takeIf { it.isFile }?.path
            }
        }.also {
            tutorial = it
            it.start()
        }
    }

    override fun onDestroyView() {
        tutorial?.stop()
        tutorial = null
        super.onDestroyView()
    }
}
