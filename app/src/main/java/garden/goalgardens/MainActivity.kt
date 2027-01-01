package garden.goalgardens

import android.media.AudioManager
import android.os.Bundle
import android.provider.Settings.Global
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    private val model: GardenModel by viewModels()
    private var today by mutableLongStateOf(0L)
    private var calm by mutableStateOf(false)

    /**
     * Debug builds can pretend it is another day, and start from a sample garden:
     * adb shell am start -S -n garden.goalgardens/.MainActivity --es today 2027-02-01 --es sample Desert
     */
    private fun now(): Long {
        val fake = if (BuildConfig.DEBUG) intent.getStringExtra("today") else null
        return (fake?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()).toEpochDay()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        volumeControlStream = AudioManager.STREAM_MUSIC // the volume keys change our sounds
        today = now()
        if (BuildConfig.DEBUG && savedInstanceState == null) intent.getStringExtra("sample")?.let { name ->
            Biome.entries.find { it.name == name }?.let { b ->
                val s = sampleGarden(b, today.date(), name = b.label)
                model.edit { d -> d.copy(gardens = d.gardens + s.gardens, goals = d.goals + s.goals, entries = d.entries + s.entries, settings = d.settings.copy(lastGarden = s.gardens[0].id, lastGoal = null)) }
            }
        }
        setContent {
            val feel = remember { Feel(applicationContext) }
            // Roll over at midnight even if the app is left open.
            LaunchedEffect(Unit) { while (true) { delay(15_000); today = now() } }
            GoalGardensApp(model, today, calm, feel)
        }
    }

    override fun onResume() {
        super.onResume()
        today = now()
        calm = Global.getFloat(contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}
