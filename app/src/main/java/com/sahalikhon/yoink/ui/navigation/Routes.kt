package com.sahalikhon.yoink.ui.navigation

/** Route names. Home, History and Settings are the three bottom-bar destinations; Queue opens from Home. */
object Routes {
    const val HOME = "home"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val QUEUE = "queue"
    const val BROWSER = "browser"

    /** Destinations that show the bottom navigation bar. */
    val MAIN: List<String> = listOf(HOME, BROWSER, QUEUE, HISTORY, SETTINGS)
}
