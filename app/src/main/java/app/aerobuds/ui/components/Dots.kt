package app.aerobuds.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import app.aerobuds.headset.Shape
import app.aerobuds.ui.theme.Aero

/** Pictures made of dots: `#` is white, `o` is red, anything else is an unlit dot. */
object Glyphs {
    private val NECKBAND = listOf(
        "...#######...",
        "..#.......#..",
        ".#.........#.",
        "#...##.##...#",
        "#...##.##...#",
        "#...o...o...#",
        "#...#...#...#",
        "##..#...#..##",
        "##..#...#..##",
        "##..#...#..##",
        "##.#.....#.##",
        "###.......###",
        ".#.........#.",
    )
    private val EARBUDS = listOf(
        ".............",
        "..##.....##..",
        ".####...####.",
        ".####...####.",
        ".####...####.",
        "..###...###..",
        "...##...##...",
        "...##...##...",
        "...##...##...",
        "...##...##...",
        "...#o...o#...",
        ".............",
        ".............",
    )

    private val HEADPHONES = listOf(
        "....#####....",
        "..##.....##..",
        ".#.........#.",
        ".#.........#.",
        "#...........#",
        "#...........#",
        "#...........#",
        "###.......###",
        "####.....####",
        "##o#.....#o##",
        "####.....####",
        "###.......###",
        ".............",
    )

    /** The app's logo: a neckband that is also an "A". */
    val LOGO = listOf(
        "...###...",
        "..#...#..",
        ".#.....#.",
        ".#.....#.",
        "#...o...#",
        "#.......#",
        "##.....##",
        "##.....##",
        "##.....##",
    )

    fun of(shape: Shape) = when (shape) {
        Shape.EARBUDS -> EARBUDS
        Shape.NECKBAND -> NECKBAND
        Shape.HEADPHONES -> HEADPHONES
    }
}

/** Decoration only: the text beside it says the same. */
@Composable
fun DotGlyph(rows: List<String>, modifier: Modifier = Modifier) {
    val columns = rows.first().length
    Canvas(modifier.aspectRatio(columns / rows.size.toFloat())) {
        val step = size.width / columns
        rows.forEachIndexed { y, row ->
            row.forEachIndexed { x, c ->
                val color = when (c) { '#' -> Aero.Text; 'o' -> Aero.Red; else -> Aero.PanelHigh }
                drawCircle(color, step * if (c == '.') 0.22f else 0.4f, Offset(step * (x + 0.5f), step * (y + 0.5f)))
            }
        }
    }
}

private const val TAIL = 9f

/** A light running along a row of dots. */
@Composable
fun DotProgress(modifier: Modifier = Modifier) {
    val phase = rememberPhase(1200, true)
    Canvas(modifier.fillMaxWidth().height(4.dp)) {
        val step = 10.dp.toPx()
        val count = (size.width / step).toInt().coerceAtLeast(1)
        val head = phase.value * (count + TAIL)
        repeat(count) { i ->
            val behind = head - i
            val level = if (behind in 0f..TAIL) 1f - behind / TAIL else 0f
            drawCircle(
                if (level > 0.85f) Aero.Red else Aero.Text.copy(alpha = 0.15f + 0.85f * level),
                size.height / 2, Offset(step * i + size.height / 2, size.height / 2),
            )
        }
    }
}
