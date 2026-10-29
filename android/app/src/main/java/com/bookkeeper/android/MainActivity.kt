package com.bookkeeper.android

import android.os.Bundle
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.bookkeeper.android.ui.auth.AuthViewModel
import com.bookkeeper.android.ui.auth.BookKeeperApp
import com.bookkeeper.android.ui.expenses.ExpensesViewModel
import com.bookkeeper.android.ui.theme.BookKeeperTheme
import com.bookkeeper.android.ui.navigation.BookKeeperDeepLink
import com.bookkeeper.android.ui.categories.CategoriesViewModel

class MainActivity : ComponentActivity() {
    private var pendingDeepLink by mutableStateOf<BookKeeperDeepLink?>(null)
    private val categoriesViewModel: CategoriesViewModel by viewModels {
        viewModelFactory {
            initializer { CategoriesViewModel((application as BookKeeperApplication).expenseRepository) }
        }
    }
    private val authViewModel: AuthViewModel by viewModels {
        viewModelFactory {
            initializer {
                AuthViewModel((application as BookKeeperApplication).authRepository)
            }
        }
    }
    private val expensesViewModel: ExpensesViewModel by viewModels {
        viewModelFactory {
            initializer {
                ExpensesViewModel((application as BookKeeperApplication).expenseRepository)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingDeepLink = BookKeeperDeepLink.parse(intent?.dataString)
        enableEdgeToEdge()
        setContent {
            BookKeeperTheme {
                BookKeeperApp(authViewModel, expensesViewModel, pendingDeepLink, categoriesViewModel) {
                    pendingDeepLink = null
                    intent.data = null
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingDeepLink = BookKeeperDeepLink.parse(intent.dataString)
    }
}
