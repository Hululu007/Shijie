package com.github.tvbox.osc.mobile.ui.home.rfw

import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.test.platform.app.InstrumentationRegistry
import com.github.tvbox.osc.mobile.cache.DiskJsonCache
import com.github.tvbox.osc.mobile.tmdb.MdbListRatings
import com.github.tvbox.osc.mobile.tmdb.TmdbResponseCache
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.mobile.ui.theme.KoreplayTheme
import com.github.tvbox.osc.mobile.ui.theme.ThemeConfig
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID
import kotlinx.coroutines.runBlocking
import me.jessyan.autosize.AutoSize
import okio.ByteString.Companion.encodeUtf8
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Real carousel rating rows backed only by isolated local fixture cache entries. */
class RfwMdbRatingsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val fixtureKey = "ratings-fixture-" + UUID.randomUUID()
    private val fixtureId = kotlin.random.Random.nextInt(600_000_000, 900_000_000)
    private val cacheFiles = mutableSetOf<File>()
    private val mounted = mutableStateOf(true)
    private val movie = mutableStateOf(true)
    private var previousKey: String? = null
    private var contentShown = false

    @Before fun setUp() {
        compose.activityRule.scenario.onActivity { AutoSize.cancelAdapt(it) }
        instrumentation.runOnMainSync {
            previousKey = TmdbStore.mdbListKey
            TmdbStore.mdbListKey = fixtureKey
        }
    }

    @After fun tearDown() {
        compose.mainClock.autoAdvance = true
        try {
            if (contentShown) {
                compose.runOnIdle { mounted.value = false }
                compose.waitForIdle()
            }
        } finally {
            previousKey?.let { key -> instrumentation.runOnMainSync { TmdbStore.mdbListKey = key } }
            cacheFiles.forEach { it.delete() }
            // Discard only in-memory copies; all other persisted application entries stay intact.
            TmdbResponseCache.dropMemory()
        }
    }

    @Test fun anInactiveAdjacentPageReadsPersistedRatingsBeforeItBecomesCurrent() {
        prime(isMovie = true, apiKey = fixtureKey, score = 8.1)
        TmdbResponseCache.dropMemory()
        show(active = false)

        compose.waitUntil(5_000) {
            compose.onAllNodes(hasContentDescription("IMDb 8.1"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("IMDb 8.1").assertIsDisplayed()
    }

    @Test fun ratingsUseApplicationAssetsWhenActivityCannotSeePluginAssets() {
        // Release mounts UI assets only on the Application. Use the test APK's
        // assets to reproduce an Activity that cannot see the rating sprite.
        val activityContext = object : ContextWrapper(compose.activity) {
            override fun getAssets(): AssetManager = instrumentation.context.assets
        }
        assertThrows(FileNotFoundException::class.java) {
            activityContext.assets.open("tmdb-rating-marks.png").use { }
        }
        prime(isMovie = true, apiKey = fixtureKey, score = 8.4)
        show(active = false, context = activityContext)

        compose.onNodeWithContentDescription("IMDb 8.4").assertIsDisplayed()
    }

    @Test fun remountingAWarmPageShowsRatingsOnItsFirstFrame() {
        prime(isMovie = true, apiKey = fixtureKey, score = 8.2)
        show(active = false)
        compose.onNodeWithContentDescription("IMDb 8.2").assertIsDisplayed()
        compose.runOnIdle { mounted.value = false }
        compose.onNodeWithContentDescription("IMDb 8.2").assertDoesNotExist()

        // Do not advance a second composition frame for an asynchronous reload to fill an empty row.
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { mounted.value = true }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithContentDescription("IMDb 8.2").assertIsDisplayed()
    }

    @Test fun switchingMediaTypeAndCredentialsKeepsEachRatingSeparate() {
        val secondKey = fixtureKey + "-second"
        prime(isMovie = true, apiKey = fixtureKey, score = 8.3)
        prime(isMovie = false, apiKey = fixtureKey, score = 6.4)
        prime(isMovie = true, apiKey = secondKey, score = 9.5)
        show(active = false)
        compose.onNodeWithContentDescription("IMDb 8.3").assertIsDisplayed()

        compose.runOnIdle { movie.value = false }
        compose.onNodeWithContentDescription("IMDb 6.4").assertIsDisplayed()
        compose.onNodeWithContentDescription("IMDb 8.3").assertDoesNotExist()
        compose.runOnIdle {
            movie.value = true
            TmdbStore.mdbListKey = secondKey
        }
        compose.onNodeWithContentDescription("IMDb 9.5").assertIsDisplayed()
        compose.onNodeWithContentDescription("IMDb 6.4").assertDoesNotExist()
    }

    @Test fun carouselRatingsOmitDenominatorsAndKeepPercentageMeaning() {
        prime(isMovie = true, apiKey = fixtureKey, score = 8.1, moreRatings = listOf(
            JSONObject().put("source", "letterboxd").put("value", 4.2),
            JSONObject().put("source", "metacritic").put("value", 82),
            JSONObject().put("source", "rogerebert").put("value", 3.5),
            JSONObject().put("source", "tomatoes").put("value", 95),
            JSONObject().put("source", "trakt").put("value", 92),
            JSONObject().put("source", "tmdb").put("value", 86),
            // A score-only result is normalized to percent even for a ten-point source.
            JSONObject().put("source", "myanimelist").put("score", 84),
        ))
        show(active = false)

        listOf("IMDb 8.1", "Letterboxd 4.2", "Metacritic 82", "Roger Ebert 3.5",
            "烂番茄影评人 95%", "Trakt 92%", "TMDB 86%", "MyAnimeList 84%")
            .forEach { compose.onNodeWithContentDescription(it).assertExists() }
        listOf("IMDb 8.1/10", "Letterboxd 4.2/5", "Metacritic 82/100", "Roger Ebert 3.5/4",
            "烂番茄影评人 95", "Trakt 92", "TMDB 86", "MyAnimeList 84")
            .forEach { compose.onNodeWithContentDescription(it).assertDoesNotExist() }
    }

    private fun prime(isMovie: Boolean, apiKey: String, score: Double, moreRatings: List<JSONObject> = emptyList()) {
        val type = if (isMovie) "movie" else "show"
        val key = "/mdblist/tmdb/$type/$fixtureId/:all-v1:${apiKey.encodeUtf8().sha256().hex()}"
        cacheFiles += File(TmdbResponseCache.dir(), DiskJsonCache.nameOf(key))
        runBlocking {
            val ratings = MdbListRatings.loadAll(fixtureId, isMovie, apiKey) { _, _ ->
                val items = JSONArray().put(JSONObject().put("source", "imdb").put("value", score))
                moreRatings.forEach(items::put)
                JSONObject().put("ids", JSONObject().put("tmdb", fixtureId)).put("type", type)
                    .put("ratings", items)
                    .toString()
            }
            assertEquals(1 + moreRatings.size, ratings.length())
            assertEquals(score, ratings.getJSONObject(0).getDouble("value"), 0.0)
        }
    }

    private fun show(active: Boolean, context: Context = compose.activity) {
        compose.setContent {
            KoreplayTheme(ThemeConfig()) {
                Box(Modifier.fillMaxSize()) {
                    CompositionLocalProvider(LocalContext provides context, LocalRfwPageActive provides active, LocalRfwStatic provides false) {
                        if (mounted.value) PeekMdbRatings(fixtureId, movie.value, Color.White)
                    }
                }
            }
        }
        contentShown = true
        compose.waitForIdle()
    }
}
