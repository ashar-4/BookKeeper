package com.bookkeeper.android

import android.app.Application
import com.bookkeeper.android.data.auth.OkHttpAuthRepository
import com.bookkeeper.android.data.expenses.OkHttpExpenseRepository
import com.bookkeeper.android.data.network.BookKeeperApiClient

/** Repositories share one session for the lifetime of this application process. */
class BookKeeperApplication : Application() {
    private val api by lazy {
        BookKeeperApiClient(BuildConfig.API_BASE_URL, allowInsecureLocalhost = BuildConfig.DEBUG)
    }

    val authRepository by lazy { OkHttpAuthRepository(api) }
    val expenseRepository by lazy { OkHttpExpenseRepository(api) }
}
