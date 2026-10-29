package com.bookkeeper.android.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookKeeperDeepLinkTest {
    @Test
    fun canonicalLinksSelectTheRequestedDestinationAndFamily() {
        assertEquals(BookKeeperDeepLink(4, BookKeeperDestination.CHARTS),
            BookKeeperDeepLink.parse("bookkeeper://family/4/charts"))
        assertEquals(BookKeeperDeepLink(17, BookKeeperDestination.EXPENSES),
            BookKeeperDeepLink.parse("bookkeeper://family/17/expenses"))
        assertEquals(BookKeeperDeepLink(31, BookKeeperDestination.ADD),
            BookKeeperDeepLink.parse("bookkeeper://family/31/add"))
    }

    @Test
    fun positiveFamilyIdBoundariesRemainWithinTheBackendSafeIntegerRange() {
        assertEquals(BookKeeperDeepLink(1, BookKeeperDestination.EXPENSES),
            BookKeeperDeepLink.parse("bookkeeper://family/1/expenses"))
        assertEquals(BookKeeperDeepLink(9_007_199_254_740_991L, BookKeeperDestination.CHARTS),
            BookKeeperDeepLink.parse("bookkeeper://family/9007199254740991/charts"))
    }

    @Test
    fun malformedMissingAndUnsupportedDestinationsAreRejectedWithoutThrowing() {
        for (value in listOf(
            null, "", " ", "bookkeeper://", "bookkeeper://family", "bookkeeper://family/1",
            "bookkeeper://family/1/", "bookkeeper://family/1/settings", "bookkeeper://family/1/CHARTS",
            "bookkeeper://family/1/%", "bookkeeper://family/1/%ZZ",
            " bookkeeper://family/1/charts", "bookkeeper://family/1/charts ",
            "bookkeeper://family/1/charts\n",
        )) assertRejected(value)
    }

    @Test
    fun queryFragmentUserInfoAndExplicitPortsCannotAlterNavigation() {
        for (value in listOf(
            "bookkeeper://family/1/charts?screen=add",
            "bookkeeper://family/1/charts?",
            "bookkeeper://family/1/charts#add",
            "bookkeeper://family/1/charts#",
            "bookkeeper://member@family/1/charts",
            "bookkeeper://member:password@family/1/charts",
            "bookkeeper://family:80/1/charts",
            "bookkeeper://family:443/1/charts",
            "bookkeeper://family:0/1/charts",
            "bookkeeper://family:/1/charts",
        )) assertRejected(value)
    }

    @Test
    fun encodedPathsCannotBecomeCanonicalNavigationAfterDecoding() {
        for (value in listOf(
            "bookkeeper://family/%31/charts",
            "bookkeeper://family/1/%63harts",
            "bookkeeper://family/1/ch%61rts",
            "bookkeeper://family/1%2Fcharts",
            "bookkeeper://family/1%2fcharts",
            "bookkeeper://family/%2F1/charts",
            "bookkeeper://family/%2531/charts",
            "bookkeeper://family/1/charts%3Fscreen=add",
            "bookkeeper://family/1/charts%23add",
            "bookkeeper://family/1/charts%00",
        )) assertRejected(value)
    }

    @Test
    fun noncanonicalUnsafeAndOverflowingFamilyIdsAreRejected() {
        for (id in listOf(
            "0", "-1", "+1", "00", "01", "00017", "1.0", "1e3", " 1", "１", "١",
            "9007199254740992", "9223372036854775807", "9223372036854775808",
            "18446744073709551616", "9".repeat(200),
        )) assertRejected("bookkeeper://family/$id/charts")
    }

    @Test
    fun linksMustUseTheExactBookKeeperFamilyOrigin() {
        for (value in listOf(
            "https://family/1/charts",
            "http://family/1/charts",
            "file://family/1/charts",
            "other://family/1/charts",
            "BOOKKEEPER://family/1/charts",
            "bookkeeper://Family/1/charts",
            "bookkeeper://families/1/charts",
            "bookkeeper://family.example.com/1/charts",
            "bookkeeper://family./1/charts",
            "bookkeeper://%66amily/1/charts",
            "bookkeeper:/family/1/charts",
            "bookkeeper:family/1/charts",
            "/family/1/charts",
        )) assertRejected(value)
    }

    @Test
    fun extraSeparatorsSegmentsAndDotPathsAreNotNormalizedIntoValidLinks() {
        for (value in listOf(
            "bookkeeper://family//1/charts",
            "bookkeeper://family/1//charts",
            "bookkeeper://family/1/charts/",
            "bookkeeper://family/1/charts/add",
            "bookkeeper://family/1/charts/../add",
            "bookkeeper://family/./1/charts",
            "bookkeeper://family/2/../1/charts",
            "bookkeeper://family//charts",
            "bookkeeper:///family/1/charts",
        )) assertRejected(value)
    }

    private fun assertRejected(value: String?) {
        assertNull("Unexpectedly accepted fixture link: $value", BookKeeperDeepLink.parse(value))
    }
}
