package dev.imagh.pft.app.ui.transactions

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneOffset

/**
 * The transaction history's words as the app's string resources build them (slice F7a): the four loan-link phrases of
 * [LoanLinkWords] (the mapper's tests use English fixtures, so this pins the real resources). A loan's name goes in
 * where `%1$s` stands, so the user's own words are never part of the fixed text.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HistoryWordsTest {
    private val words =
        buildHistoryTexts(ApplicationProvider.getApplicationContext<Context>().resources, ZoneOffset.UTC).links.loans

    private val goalWords =
        buildHistoryTexts(ApplicationProvider.getApplicationContext<Context>().resources, ZoneOffset.UTC).links.goals

    @Test
    fun `a goal link reads Added to goal and the name, and its end Removed from goal`() {
        goalWords.added("Emergency fund") shouldBe "Added to goal Emergency fund"
        goalWords.removed shouldBe "Removed from goal"
    }

    @Test
    fun `a link reads Linked to loan and the name`() {
        words.linked("Home loan") shouldBe "Linked to loan Home loan"
    }

    @Test
    fun `an unlink reads Unlinked from loan`() {
        words.unlinked shouldBe "Unlinked from loan"
    }

    @Test
    fun `a conversion reads Converted to EMI and the name`() {
        words.converted("iPhone EMI") shouldBe "Converted to EMI · iPhone EMI"
    }

    @Test
    fun `an undone conversion reads Conversion undone`() {
        words.conversionUndone shouldBe "Conversion undone"
    }
}
