package dev.jdtech.jellyfin.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Generates the app's baseline profile (`baseline-prof.txt`).
 *
 * Run on a rooted/userdebug device (or an emulator) via:
 * `./gradlew :app:phone:generateLibreReleaseBaselineProfile -Pfindroid.debugSigning`
 * The generated profile is copied into `app/phone/src/main/baseline-prof.txt`.
 *
 * The journey only uses the package name and UIAutomator selectors, so the generator module
 * does not depend on app internals. Every interaction is defensive: the profile is collected
 * from whatever the app shows (home screen when a server is configured, welcome screen
 * otherwise), and a stale UI object must never fail the run.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generateStartupAndScrollProfile() {
        rule.collect(packageName = "dev.jdtech.jellyfin", includeInStartupProfile = true) {
            pressHome()
            startActivityAndWait()
            device.waitForIdle()

            repeat(3) {
                val scrollable = device.wait(Until.findObject(By.scrollable(true)), 5_000)
                if (scrollable != null) {
                    try {
                        scrollable.fling(Direction.DOWN)
                        device.waitForIdle()
                    } catch (_: Exception) {
                        // The node can go stale while the screen is still loading; retry next pass.
                    }
                }
                val again = device.wait(Until.findObject(By.scrollable(true)), 5_000)
                if (again != null) {
                    try {
                        again.fling(Direction.UP)
                        device.waitForIdle()
                    } catch (_: Exception) {
                        // Ignored on purpose, see above.
                    }
                }
            }
        }
    }
}
