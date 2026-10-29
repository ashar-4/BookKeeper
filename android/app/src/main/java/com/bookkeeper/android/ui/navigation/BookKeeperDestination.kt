package com.bookkeeper.android.ui.navigation

import androidx.annotation.StringRes
import com.bookkeeper.android.R
import java.net.URI

enum class BookKeeperDestination(val route: String, @param:StringRes val label: Int) {
    CHARTS("charts", R.string.nav_charts),
    EXPENSES("expenses", R.string.nav_expenses),
    ADD("add", R.string.nav_add),
}

/** Links request navigation only. The authenticated family list remains the access gate. */
data class BookKeeperDeepLink(val familyId: Long, val destination: BookKeeperDestination) {
    companion object {
        fun parse(value: String?): BookKeeperDeepLink? = runCatching {
            val uri = URI(value ?: return null)
            if (uri.scheme != "bookkeeper" || uri.rawAuthority != "family" || uri.host != "family" || uri.userInfo != null ||
                uri.port != -1 || uri.query != null || uri.fragment != null) return null
            val match = Regex("/([1-9][0-9]*)/(charts|expenses|add)").matchEntire(uri.rawPath ?: "") ?: return null
            val id = match.groupValues[1].toLongOrNull()?.takeIf { it <= 9_007_199_254_740_991L } ?: return null
            BookKeeperDeepLink(id, BookKeeperDestination.entries.first { it.route == match.groupValues[2] })
        }.getOrNull()
    }
}
