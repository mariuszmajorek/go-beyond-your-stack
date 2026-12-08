package beyond

import io.kotest.assertions.withClue
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.doubles.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ThemeTest {
    @Test
    fun `contrast ratio follows the WCAG formula`() {
        contrastRatio("#000000", "#ffffff") shouldBe (21.0 plusOrMinus 0.01)
        contrastRatio("#777777", "#ffffff") shouldBe (4.48 plusOrMinus 0.01)
        contrastRatio("#ffffff", "#ffffff") shouldBe (1.0 plusOrMinus 0.01)
    }

    @Test
    fun `every text and UI color meets WCAG AA in both modes`() {
        for (palette in listOf(LIGHT_PALETTE, DARK_PALETTE)) {
            for (pair in palette.contrastPairs()) {
                withClue("${palette.name}: ${pair.label}") {
                    contrastRatio(pair.foreground, pair.background) shouldBeGreaterThanOrEqual pair.minimum
                }
            }
        }
    }
}
