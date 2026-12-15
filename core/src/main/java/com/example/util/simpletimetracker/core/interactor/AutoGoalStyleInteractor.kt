package com.example.util.simpletimetracker.core.interactor

import com.example.util.simpletimetracker.core.mapper.IconImageMapper
import com.example.util.simpletimetracker.domain.color.model.AppColor
import com.example.util.simpletimetracker.domain.recordType.interactor.RecordTypeInteractor
import com.example.util.simpletimetracker.domain.recordType.model.RecordType
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Picks an icon and a color for a new daily goal so the user only needs to type a description.
 *
 * Icon: matched from words in the description (keyword table first, then the
 * built-in icon search hints), falling back to a generic icon not used yet.
 * Color: the palette color used by the fewest existing goals, in an order that
 * keeps neighbouring goals visually distinct.
 */
@Singleton
class AutoGoalStyleInteractor @Inject constructor(
    private val recordTypeInteractor: RecordTypeInteractor,
    private val iconImageMapper: IconImageMapper,
) {

    // iconName -> lowercase search words (icon name parts + search hints).
    @Volatile
    private var iconIndex: Map<String, Set<String>>? = null

    suspend fun pick(description: String): Style {
        val existing = recordTypeInteractor.getAll()
        return Style(
            icon = pickIcon(description, existing.map(RecordType::icon).toSet()),
            color = pickColor(existing),
        )
    }

    fun pickIcon(
        description: String,
        usedIcons: Set<String> = emptySet(),
    ): String {
        val index = getIconIndex()
        val words = tokenize(description)

        // 1. Curated keywords ("reading" -> "read", "running" -> "run").
        for (word in words) {
            val match = keywordIcons.entries.firstOrNull { (keyword, _) -> matchesKeyword(word, keyword) }
            val icon = match?.value?.let(::toIconName)
            if (icon != null && icon in index) return icon
        }

        // 2. Built-in icon search hints, best scoring icon wins.
        if (words.isNotEmpty()) {
            val best = index.entries
                .map { (icon, hints) -> icon to words.count { word -> word in hints } }
                .filter { it.second > 0 }
                .maxWithOrNull(compareBy<Pair<String, Int>> { it.second }.thenBy { it.first !in usedIcons })
            if (best != null) return best.first
        }

        // 3. Generic fallback, preferring one not used by other goals.
        val fallbacks = fallbackIcons.map(::toIconName).filter { it in index }
        return fallbacks.firstOrNull { it !in usedIcons }
            ?: fallbacks.getOrNull(description.hashCode().mod(fallbacks.size.coerceAtLeast(1)))
            ?: DEFAULT_ICON
    }

    fun pickColor(existing: List<RecordType>): AppColor {
        val usage = existing
            .filter { it.color.colorInt.isEmpty() && it.color.gradient == null }
            .groupingBy { it.color.colorId }
            .eachCount()
        val colorId = colorOrder.minBy { usage[it] ?: 0 }
        return AppColor(colorId = colorId, colorInt = "", gradient = null)
    }

    @Synchronized
    private fun getIconIndex(): Map<String, Set<String>> {
        iconIndex?.let { return it }
        val index = mutableMapOf<String, Set<String>>()
        iconImageMapper.getAvailableImages(loadSearchHints = true).values.flatten().forEach { image ->
            val nameWords = image.iconName
                .removePrefix("ic_")
                .removeSuffix("_24px")
                .split('_')
            val hintWords = image.iconSearch.lowercase().split(' ')
            val words = (nameWords + hintWords).filter { it.length >= 3 }.toSet()
            index[image.iconName] = (index[image.iconName].orEmpty()) + words
        }
        return index.also { iconIndex = it }
    }

    private fun tokenize(text: String): List<String> {
        return text.lowercase()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 2 && it !in stopWords }
    }

    private fun matchesKeyword(word: String, keyword: String): Boolean {
        if (word == keyword) return true
        if (keyword.length >= 4) return word.startsWith(keyword)
        // Short keywords only match simple word forms, so "art" doesn't match "article".
        val doubled = keyword + keyword.last()
        return word in setOf(
            keyword + "s", keyword + "ing", doubled + "ing", keyword + "er", doubled + "er", keyword + "ers",
        )
    }

    private fun toIconName(name: String): String = "ic_${name}_24px"

    data class Style(
        val icon: String,
        val color: AppColor,
    )

    companion object {
        private const val DEFAULT_ICON = "ic_star_24px"

        // Palette indexes from ColorMapper.availableColors, spread around the color wheel.
        // Black (0) is left out on purpose.
        private val colorOrder = listOf(6, 1, 10, 15, 3, 9, 2, 13, 5, 16, 8, 11, 4, 14, 7, 12, 17, 18)

        private val stopWords = setOf(
            "the", "and", "for", "with", "my", "to", "of", "on", "in", "at", "do", "go", "some", "more",
            "daily", "day", "every", "time", "minutes", "mins", "min", "hour", "hours", "practice",
        )

        private val fallbackIcons = listOf(
            "star", "flag", "lightbulb", "emoji_events", "favorite", "check_circle", "whatshot", "timer",
        )

        // Keyword (or word prefix) -> material icon name without "ic_" and "_24px".
        private val keywordIcons: Map<String, String> = linkedMapOf(
            // Learning & reading.
            "read" to "menu_book", "book" to "menu_book", "novel" to "menu_book", "bible" to "menu_book",
            "study" to "school", "learn" to "school", "class" to "school", "course" to "school",
            "homework" to "school", "exam" to "school", "lesson" to "school", "research" to "science",
            "language" to "translate", "spanish" to "translate", "french" to "translate",
            "german" to "translate", "japanese" to "translate", "chinese" to "translate",
            "italian" to "translate", "duolingo" to "translate", "vocab" to "translate",
            "math" to "functions", "science" to "science",
            // Writing & creative.
            "journal" to "history_edu", "diary" to "history_edu", "write" to "edit", "writing" to "edit",
            "blog" to "edit", "essay" to "edit", "poem" to "edit", "draw" to "brush", "sketch" to "brush",
            "paint" to "palette", "art" to "palette", "design" to "design_services",
            "photo" to "photo_camera", "camera" to "photo_camera", "video" to "videocam",
            "edit" to "edit",
            // Music.
            "guitar" to "music_note", "piano" to "music_note", "music" to "music_note",
            "sing" to "mic", "violin" to "music_note", "drum" to "music_note", "song" to "music_note",
            "podcast" to "mic", "listen" to "headset",
            // Tech & work.
            "code" to "code", "coding" to "code", "program" to "code", "develop" to "code",
            "leetcode" to "code", "kotlin" to "code", "python" to "code", "android" to "android",
            "work" to "work", "job" to "work", "office" to "work", "project" to "assignment",
            "email" to "email", "mail" to "email", "inbox" to "email", "meeting" to "groups",
            "plan" to "event_note", "review" to "assignment", "admin" to "assignment",
            "budget" to "account_balance_wallet", "finance" to "attach_money", "money" to "attach_money",
            "invest" to "trending_up", "side" to "lightbulb", "idea" to "lightbulb",
            // Fitness & health.
            "gym" to "fitness_center", "workout" to "fitness_center", "lift" to "fitness_center",
            "weight" to "fitness_center", "strength" to "fitness_center", "exercise" to "fitness_center",
            "pushup" to "fitness_center", "run" to "directions_run", "jog" to "directions_run",
            "cardio" to "directions_run", "walk" to "directions_walk", "step" to "directions_walk",
            "hike" to "terrain", "bike" to "directions_bike", "cycl" to "directions_bike",
            "swim" to "pool", "row" to "rowing", "stretch" to "accessibility_new",
            "yoga" to "self_improvement", "meditat" to "self_improvement", "mindful" to "self_improvement",
            "breath" to "self_improvement", "pray" to "self_improvement", "relax" to "spa",
            "sleep" to "hotel", "nap" to "hotel", "rest" to "weekend",
            "soccer" to "sports_soccer", "football" to "sports_football", "basketball" to "sports_basketball",
            "tennis" to "sports_tennis", "golf" to "sports_golf", "baseball" to "sports_baseball",
            "volleyball" to "sports_volleyball", "hockey" to "sports_hockey", "cricket" to "sports_cricket",
            "health" to "healing", "doctor" to "local_hospital", "therapy" to "psychology",
            // Home & life.
            "cook" to "restaurant", "meal" to "restaurant", "eat" to "restaurant", "food" to "restaurant",
            "bake" to "cake", "breakfast" to "free_breakfast", "coffee" to "local_cafe",
            "clean" to "cleaning_services", "tidy" to "cleaning_services", "chore" to "cleaning_services",
            "laundry" to "local_laundry_service", "house" to "home", "home" to "home",
            "garden" to "local_florist", "plant" to "local_florist", "repair" to "build",
            "diy" to "handyman", "shop" to "shopping_cart", "grocer" to "local_grocery_store",
            "drive" to "directions_car", "commute" to "directions_car", "travel" to "flight",
            // People.
            "family" to "family_restroom", "kid" to "child_care", "child" to "child_care",
            "baby" to "child_friendly", "friend" to "group", "social" to "group", "date" to "favorite",
            "partner" to "favorite", "call" to "phone", "phone" to "phone", "chat" to "chat",
            "dog" to "pets", "cat" to "pets", "pet" to "pets", "puppy" to "pets", "kitten" to "pets",
            "kitty" to "pets", "volunteer" to "volunteer_activism",
            // Entertainment.
            "game" to "sports_esports", "gaming" to "sports_esports", "chess" to "extension",
            "puzzle" to "extension", "movie" to "movie", "film" to "movie", "tv" to "tv",
            "netflix" to "tv", "youtube" to "ondemand_video", "news" to "article",
        )
    }
}
