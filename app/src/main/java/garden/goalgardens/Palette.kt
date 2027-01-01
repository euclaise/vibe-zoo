package garden.goalgardens

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import kotlin.random.Random

/** Petal, drink and button colours a goal can wear. */
class Tint(val name: String, val main: Color, val deep: Color, val light: Color)

val tints = listOf(
    Tint("Sunshine", Color(0xFFFFCB45), Color(0xFFF29F1F), Color(0xFFFFE795)),
    Tint("Rosy", Color(0xFFFF93AE), Color(0xFFE8628A), Color(0xFFFFCEDA)),
    Tint("Lilac", Color(0xFFB9A2F5), Color(0xFF8B6FDB), Color(0xFFE0D5FF)),
    Tint("Rain", Color(0xFF6CBFF3), Color(0xFF3190D2), Color(0xFFBFE5FF)),
    Tint("Peach", Color(0xFFFFA873), Color(0xFFEB7443), Color(0xFFFFD6B8)),
    Tint("Mint", Color(0xFF79D9B6), Color(0xFF35AB85), Color(0xFFC6F5E2)),
)
fun Goal.tint() = tints[tint.mod(tints.size)]

/** The colours of one garden's world. */
class World(
    val skyTop: Color, val skyLow: Color, val cloud: Color,
    val ground: Color, val groundDeep: Color, val soil: Color, val soilDeep: Color,
    val leaf: Color, val leafDeep: Color,
    /** The panel at the bottom of the screen: soil seen from the side. */
    val panel: Color, val panelSoft: Color,
    /** Text on the sky. */
    val ink: Color,
)

val Biome.world: World get() = when (this) {
    Biome.Meadow -> World(
        Color(0xFF8FD3F4), Color(0xFFDDF5FA), Color(0xFFFFFFFF),
        Color(0xFF93D977), Color(0xFF6FBF5C), Color(0xFFA9785C), Color(0xFF8A5C48),
        Color(0xFF5DB765), Color(0xFF3F9654), Color(0xFF5E3F4A), Color(0xFF795563), Color(0xFF1E4257))
    Biome.Desert -> World(
        Color(0xFFFFC2A8), Color(0xFFFFEBCF), Color(0xFFFFF6EA),
        Color(0xFFF7D595), Color(0xFFE6B76E), Color(0xFFD48B63), Color(0xFFB66D4F),
        Color(0xFF63BD8D), Color(0xFF41996F), Color(0xFF7D4150), Color(0xFF9C5A66), Color(0xFF662F42))
    Biome.Glow -> World(
        Color(0xFF2A2560), Color(0xFF6A56A8), Color(0xFF8674C4),
        Color(0xFF5C9A97), Color(0xFF42797F), Color(0xFF51407F), Color(0xFF3C2F66),
        Color(0xFF6FC9A5), Color(0xFF469C86), Color(0xFF231C48), Color(0xFF3D3370), Color(0xFFF6F0FF))
    Biome.Pond -> World(
        Color(0xFFA7E3DC), Color(0xFFEAF8E6), Color(0xFFFFFFFF),
        Color(0xFF7CCBE0), Color(0xFF55ADC9), Color(0xFF86B57A), Color(0xFF64945F),
        Color(0xFF63BF86), Color(0xFF3F9A6B), Color(0xFF1F5163), Color(0xFF36708A), Color(0xFF17465A))
}

enum class Petal { Round, Pointy, Heart, Ruffled }

/** How a month's flowers and ground differ from the other months'. Always the same for a month. */
class Variation(month: Int) {
    private val r = Random(month * 7919 + 13)
    val petal = Petal.entries[(month + month / 4) % 4]
    val petals = r.nextInt(10, 15)
    val double = r.nextFloat() < .45f
    val stripes = r.nextFloat() < .5f
    private val shift = listOf(Color(0xFFFF8FB1), Color(0xFFFFF3B0), Color(0xFFFF9B5E), Color(0xFFCDA8FF))[r.nextInt(4)]
    fun petalColor(c: Color) = lerp(c, shift, .22f)
    fun tip(c: Color) = lerp(c, shift, .6f)
    val center = listOf(Color(0xFF9A6240), Color(0xFFB9743F), Color(0xFF8C5560), Color(0xFFD08A3E))[r.nextInt(4)]
    val season = when (month % 12) { 11, 0, 1 -> 0; 2, 3, 4 -> 1; 5, 6, 7 -> 2; else -> 3 }
    fun ground(c: Color): Color = when (season) {
        0 -> lerp(c, Color(0xFFEAF6FF), .42f)
        1 -> lerp(c, Color(0xFFFFE3EE), .10f + r.nextFloat() * .02f)
        2 -> lerp(c, Color(0xFFFFE36B), .16f)
        else -> lerp(c, Color(0xFFF2994F), .30f)
    }
}
private val variations = HashMap<Int, Variation>()
fun variation(month: Int) = variations.getOrPut(month) { Variation(month) }
