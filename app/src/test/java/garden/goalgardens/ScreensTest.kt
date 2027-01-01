package garden.goalgardens

import android.app.Application
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/** Drives the real screens on the JVM and saves pictures of them to build/shots. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi", application = Application::class)
abstract class Screens {
    @get:Rule val rule = createComposeRule()
    protected val thursday = LocalDate.of(2026, 12, 31)
    protected lateinit var model: GardenModel
    protected val today = mutableLongStateOf(thursday.toEpochDay())

    protected fun shot(name: String) = captureScreenRoboImage("build/shots/$name.png")
    protected fun sheet(name: String) {
        pass(50); rule.runOnIdle {}; pass(1500)
        // Sheets live in their own window, so draw that window's view directly.
        val view = (rule.onNode(isDialog()).fetchSemanticsNode().root as androidx.compose.ui.platform.ViewRootForTest).view
        rule.runOnUiThread {
            val b = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(b))
            java.io.File("build/shots").mkdirs()
            java.io.File("build/shots/$name.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    /** Goal tabs scroll, so a tab may be off screen; this presses it all the same. */
    protected fun tab(name: String) = rule.onNodeWithText(name).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
    protected fun pass(ms: Long) = rule.mainClock.advanceTimeBy(ms)
    protected fun start(data: AppData, calm: Boolean = false) {
        val app = ApplicationProvider.getApplicationContext<Application>()
        rule.mainClock.autoAdvance = false
        model = GardenModel(app); model.edit { data }
        val feel = Feel(app)
        rule.setContent { GoalGardensApp(model, today.longValue, calm, feel) }
        pass(1500)
    }
    protected fun sample(b: Biome) = sampleGarden(b, thursday).let { it.copy(settings = Settings(sound = false, haptics = false)) }
    protected fun done(d: AppData, day: Long = thursday.toEpochDay()): WeekState = Ledger(d).week(d.goals[0], weekStart(day, false))
}

class PictureTest : Screens() {
    @Test fun plantSheet() {
        rule.setContent {
            Canvas(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFFBFE6F2))) {
                val u = size.width / 1000f
                val rows = Biome.entries.map { it to GoalKind.Amount } + listOf(GoalKind.Checklist, GoalKind.Habit, GoalKind.Weekly).map { Biome.Meadow to it }
                rows.forEachIndexed { r, (b, k) ->
                    for (c in 0..5) translate((90 + c * 165) * u, (270 + r * 275) * u) { scale(u, Offset.Zero) {
                        val g = c / 4f; val n = if (k == GoalKind.Weekly) 4 else 7
                        plant(b, k, tints[(r + c / 5) % 6], variation(24300 + r + c), Pose(g.coerceAtMost(1f), if (c >= 4) 1f else 0f, List(n) { if (it < g * n) 1f else 0f }, if (c == 5) 1f else 0f, .3f))
                    } }
                }
            }
        }
        shot("plants")
    }

    @Test fun midnightAndNewMonth() {
        start(sample(Biome.Meadow))
        today.longValue += 4; pass(2500) // Monday 4 January: a new week in a new plot
        rule.onNodeWithText("$0 of $1,500 this week").assertExists(); shot("new-month")
    }
}

class MeadowTest : Screens() {
    @Test fun meadow() {
        start(sample(Biome.Meadow)); shot("meadow-1-close")
        rule.onNodeWithContentDescription("See the whole month").performClick(); pass(1500); shot("meadow-2-month")
        rule.onNodeWithText("Garden").performClick(); pass(1500); shot("meadow-3-garden")
        rule.onNodeWithContentDescription("Back to this week").performClick(); pass(1500)
        tab("Little jobs"); pass(1500); shot("meadow-4-list")
        tab("Go for a walk"); pass(1500); shot("meadow-5-habit")
        rule.onNodeWithContentDescription("New goal").performClick(); pass(1500); sheet("meadow-6-new")
        rule.onNodeWithText("Once a day").performClick(); pass(600); sheet("meadow-7-new-habit")
    }
}

class BiomesTest : Screens() {
    @Test fun otherBiomes() { start(sample(Biome.Desert)); shot("desert-close")
        for (b in listOf(Biome.Glow, Biome.Pond)) { model.edit { sample(b) }; pass(1800); shot("${b.name.lowercase()}-close")
            rule.onNodeWithContentDescription("See the whole month").performClick(); pass(1500); shot("${b.name.lowercase()}-month") } }
}

class FillTest : Screens() {
    @Test fun fillingTheDayPoursAndFillingTheWeekBlooms() {
        val base = sample(Biome.Meadow); val g = base.goals[0]; val ws = weekStart(thursday.toEpochDay(), false)
        // $1,100 so far this week with $145 of it today: $105 more fills the day, but not the week.
        start(base.copy(entries = base.entries.filter { it.goalId != g.id || it.day < ws } +
            Entry(goalId = g.id, day = ws, amount = 95_500) + Entry(goalId = g.id, day = ws + 3, amount = 14_500)))
        rule.onNodeWithContentDescription("Add $100").performClick(); pass(250); shot("fill-1-toss")
        pass(1500); assertFalse(done(model.data.value).days[3].hit)
        rule.onNodeWithContentDescription("Add $10").performClick(); pass(1900); shot("fill-2-pour")
        pass(2300); shot("fill-3-day-full"); assertTrue(done(model.data.value).days[3].hit)
        pass(3000)
        rule.onNodeWithText("Undo").performClick(); pass(1500); assertFalse(done(model.data.value).days[3].hit)
        rule.onNodeWithContentDescription("Add $10").performClick(); pass(7000)
        repeat(2) { rule.onNodeWithContentDescription("Add $100").performClick(); pass(300) }
        assertFalse(done(model.data.value).hit)
        rule.onNodeWithContentDescription("Add $100").performClick(); pass(1500); shot("fill-4-bloom")
        assertTrue(done(model.data.value).hit)
        pass(4500); shot("fill-5-zoomed")
        rule.onNodeWithText("Visit").assertExists()
    }
}

class CalmTest : Screens() {
    @Test fun numberPadAddsAnAmount() {
        start(sample(Biome.Meadow))
        val before = model.data.value.entries.size
        rule.onNodeWithContentDescription("Add another amount").performClick(); pass(1500)
        for (k in listOf("1", "2", "Decimal point", "5")) { rule.onNodeWithContentDescription(k).performClick(); pass(200) }
        rule.onNodeWithText("$12.5").assertExists()
        rule.onNodeWithContentDescription("Add $25 to the amount").performClick(); pass(200)
        rule.onNodeWithText("$37.50").assertExists(); sheet("number-pad")
        rule.onNodeWithText("Pour in $37.50").performClick(); pass(1500)
        assertEquals(before + 1, model.data.value.entries.size); assertEquals(3_750L, model.data.value.entries.last().amount)
    }

    @Test fun worksWithAnimationsOff() {
        start(sample(Biome.Pond), calm = true)
        tab("Go for a walk"); pass(300)
        val before = model.data.value.entries.size
        rule.onNodeWithText("Hold to water").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); pass(500)
        assertEquals(before + 1, model.data.value.entries.size)
        rule.onNodeWithText("Done today").assertExists()
    }
}

class FirstRunTest : Screens() {
    @Test fun ownUnits() {
        start(AppData(gardens = listOf(Garden(name = "G", biome = Biome.Meadow, created = thursday.toEpochDay())), settings = Settings(sound = false)))
        fun press(text: String) { rule.onNodeWithText(text).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); pass(400) }
        press("Plant a goal"); pass(1000)
        rule.onNodeWithText("Income").performTextInput("Water"); pass(200)
        rule.onNodeWithText("Name of the unit").assertDoesNotExist(); scrolled("units-money")
        press("Something else")
        rule.onNodeWithText("Name of the unit").performTextInput("glasses"); pass(200)
        rule.onNodeWithContentDescription("Daily target").performTextReplacement("8"); rule.onNodeWithContentDescription("Weekly target").performTextReplacement("50"); pass(300)
        scrolled("units-own"); press("Plant it"); pass(1500)
        val g = model.data.value.goals.single()
        assertEquals("8 glasses", g.format(g.targets[0].day)); assertEquals("50 glasses", g.format(g.targets[0].week))
    }
    private fun scrolled(name: String) {
        rule.onNodeWithText("Plant it").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        rule.onAllNodes(hasScrollAction()).onLast().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.ScrollBy) { it(0f, 1400f) }
        sheet(name)
    }

    @Test fun listItemsAreEnteredOneAtATime() {
        start(AppData(gardens = listOf(Garden(name = "G", biome = Biome.Meadow, created = thursday.toEpochDay())), settings = Settings(sound = false)))
        fun press(text: String) { rule.onNodeWithText(text).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); pass(400) }
        press("Plant a goal"); pass(1000); press("To-do list")
        rule.onNodeWithText("Little jobs").performTextInput("Chores"); pass(200)
        rule.onNodeWithText("Add another").assertDoesNotExist()
        rule.onNodeWithContentDescription("Item 1").performTextInput("Dishes"); pass(200)
        press("Add another")
        rule.onNodeWithContentDescription("Item 2").assertIsFocused().performTextInput("Water plants"); pass(200)
        rule.onNodeWithContentDescription("Item 2").performImeAction(); pass(400) // the keyboard's next key adds one too
        rule.onNodeWithContentDescription("Item 3").assertIsFocused().performTextInput("Oops"); pass(200)
        press("Add another"); sheet("list-items")
        rule.onNodeWithContentDescription("Remove item 3").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); pass(300)
        press("Plant it"); pass(1500)
        assertEquals(listOf("Dishes", "Water plants"), model.data.value.goals.single().items.map { it.name })
    }

    @Test fun firstRun() {
        start(AppData()); shot("first-1-welcome")
        rule.onNodeWithText("Open my garden").performClick(); pass(1500); shot("first-2-empty")
        rule.onNodeWithText("Plant a goal").performClick(); pass(1500)
        rule.onNodeWithText("Income").performTextInput("Income"); pass(300)
        rule.onNodeWithText("Plant it").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); pass(2500); shot("first-3-planted")
        val g = model.data.value.goals.single(); assertEquals(25_000L, g.targets[0].day); assertEquals(150_000L, g.targets[0].week)
        rule.onNodeWithContentDescription("Gardens and settings").performClick(); pass(1500); sheet("first-4-gardens")
    }
}
