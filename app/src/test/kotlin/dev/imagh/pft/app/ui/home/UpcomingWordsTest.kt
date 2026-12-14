package dev.imagh.pft.app.ui.home

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * The real words of Home's Upcoming section ([upcomingWords] over the app's string resources, slice E E4f):
 * [UpcomingRowMapperTest] proves the mapper puts the pieces together with stand-in words; this proves the pieces
 * read as the plan words them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class UpcomingWordsTest {
    private val words =
        upcomingWords(ApplicationProvider.getApplicationContext<Context>().resources, Locale.forLanguageTag("en-IN"))

    @Test
    fun `the title and the See all links`() {
        words.title shouldBe "Upcoming"
        words.seeAll shouldBe "See all"
        words.seeAllCount(4) shouldBe "See all (4)"
    }

    @Test
    fun `in days agrees with its count`() {
        words.inDays(1) shouldBe "in 1 day"
        words.inDays(3) shouldBe "in 3 days"
        words.inDays(7) shouldBe "in 7 days"
    }
}
