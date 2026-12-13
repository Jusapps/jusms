package org.jusapps.jusms

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dev.chrisbanes.haze.hazeSource
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.navigation.navArgument
import org.jusapps.jusms.sms.Notifier
import org.jusapps.jusms.ui.AppViewModel
import org.jusapps.jusms.ui.CategoriesScreen
import org.jusapps.jusms.ui.ConversationScreen
import org.jusapps.jusms.ui.InboxScreen
import org.jusapps.jusms.ui.ModelsScreen
import org.jusapps.jusms.ui.NewMessageScreen
import org.jusapps.jusms.ui.RulesScreen
import org.jusapps.jusms.ui.SettingsScreen
import org.jusapps.jusms.ui.JusmsTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    /** A thread to open (from a notification). */
    private val openThread = MutableStateFlow<Pair<Long, String?>?>(null)

    /** An address and draft to compose (from an sms:/smsto: link). */
    private val compose = MutableStateFlow<Pair<String, String>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handle(intent)
        setContent { JusmsTheme { org.jusapps.jusms.ui.CategoryColors(vm) { org.jusapps.jusms.ui.LinkGuardHost { AppNav() } } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        vm.refreshStatus()
    }

    private fun handle(intent: Intent?) {
        intent ?: return
        val threadId = intent.getLongExtra(Notifier.EXTRA_THREAD_ID, -1)
        if (threadId > 0) {
            openThread.value = threadId to intent.getStringExtra(Notifier.EXTRA_FOCUS)
            return
        }
        if (intent.action == Intent.ACTION_SENDTO || intent.action == Intent.ACTION_SEND) {
            val data = intent.data
            if (data?.scheme in setOf("sms", "smsto", "mms", "mmsto")) {
                val address = Uri.decode(data!!.schemeSpecificPart.substringBefore('?'))
                    .split(',', ';').firstOrNull()?.trim().orEmpty()
                val body = intent.getStringExtra("sms_body")
                    ?: intent.getStringExtra(Intent.EXTRA_TEXT)
                    ?: data.getQueryParameterSafe("body")
                    ?: ""
                if (address.isNotEmpty()) compose.value = address to body
            }
        }
    }

    private fun Uri.getQueryParameterSafe(key: String): String? =
        runCatching { Uri.parse("x://y?" + schemeSpecificPart.substringAfter('?', "")).getQueryParameter(key) }.getOrNull()

    @Composable
    private fun AppNav() {
        val nav = rememberNavController()
        val pendingThread by openThread.collectAsState()
        val pendingCompose by compose.collectAsState()

        LaunchedEffect(pendingThread) {
            pendingThread?.let { (threadId, focus) ->
                // In its merged group if it's in one (where the inbox opens it
                // too). Just started: wait briefly for the list to load.
                val conv = kotlinx.coroutines.withTimeoutOrNull(2000) {
                    vm.conversations.first { list -> list.isNotEmpty() }
                }?.firstOrNull { threadId in it.threadIds }
                val at = focus?.let { "focus=${Uri.encode(it)}&readAll=true" }
                val route = if (conv?.groupKey != null) "group/${Uri.encode(conv.groupKey)}" + (at?.let { "?$it" } ?: "")
                else "thread/$threadId" + (at?.let { "?$it" } ?: "")
                // A fresh screen even if this chat is already open, so it lands
                // on the message and plays the beat.
                nav.navigate(route) { popUpTo("inbox") }
                // Only now: clearing it earlier restarts this effect, cancelling the wait above.
                openThread.value = null
            }
        }
        LaunchedEffect(pendingCompose) {
            pendingCompose?.let { (address, body) ->
                compose.value = null
                vm.threadFor(address)?.let { id ->
                    nav.navigate("thread/$id?draft=${Uri.encode(body)}") { launchSingleTop = true }
                }
            }
        }

        // Opens a message from Due or Money: in its merged group if it has one,
        // at the message (which gets the beat).
        fun openAt(threadId: Long, focus: String?) {
            val conv = vm.conversations.value.firstOrNull { threadId in it.threadIds }
            val at = focus?.let { "?focus=${Uri.encode(it)}" }.orEmpty()
            nav.navigate(if (conv?.groupKey != null) "group/${Uri.encode(conv.groupKey)}$at" else "thread/$threadId$at")
        }

        val entry by nav.currentBackStackEntryAsState()
        val route = entry?.destination?.route
        val tick by vm.tick.collectAsState()
        // Due's badge: bills overdue or due within three days.
        val dueSoon by androidx.compose.runtime.produceState(0, tick) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val today = org.jusapps.jusms.finance.Dues.startOfDay(System.currentTimeMillis())
                org.jusapps.jusms.finance.MoneyData.load(this@MainActivity, tick).dues.count {
                    it.status != org.jusapps.jusms.finance.DueStatus.PAID &&
                        it.dueAt >= today - 30 * org.jusapps.jusms.finance.Dues.DAY &&
                        it.dueAt <= today + 3 * org.jusapps.jusms.finance.Dues.DAY
                }
            }
        }

        // The four places, along the bottom; shown only on them (a chat or a
        // settings page has the whole screen).
        // The bar floats over the screens (they scroll on behind it, blurred) and
        // slides away on screens that aren't tabs.
        val hazeState = androidx.compose.runtime.remember { dev.chrisbanes.haze.HazeState() }
        val onTab = route in org.jusapps.jusms.ui.Tabs.routes
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
        androidx.compose.runtime.CompositionLocalProvider(
            org.jusapps.jusms.ui.LocalBarClearance provides if (onTab) org.jusapps.jusms.ui.Tabs.Clearance else 0.dp,
        ) {
        // Screens fade, one over the other: the new screen fades in on top of
        // the old (which stays solid underneath); going back, the old fades
        // out over the one returning. Never both see-through at once, so
        // nothing behind them flashes through.
        NavHost(
            navController = nav, startDestination = "inbox",
            modifier = androidx.compose.ui.Modifier.fillMaxSize().hazeSource(hazeState),
            enterTransition = { androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220)) },
            exitTransition = { androidx.compose.animation.ExitTransition.KeepUntilTransitionsFinished },
            popEnterTransition = { androidx.compose.animation.EnterTransition.None },
            popExitTransition = { androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200)) },
        ) {
            composable("inbox") {
                InboxScreen(
                    vm = vm,
                    onOpenThread = { nav.navigate("thread/$it") },
                    onOpenGroup = { nav.navigate("group/${Uri.encode(it)}") },
                    onOpenMessage = { threadId, groupKey, focus ->
                        if (groupKey != null) nav.navigate("group/${Uri.encode(groupKey)}?focus=${Uri.encode(focus)}")
                        else nav.navigate("thread/$threadId?focus=${Uri.encode(focus)}")
                    },
                    onNewMessage = { nav.navigate("new") },
                    onSettings = { nav.navigate("settings") },
                )
            }
            composable(
                "thread/{threadId}?draft={draft}&focus={focus}&category={category}&readAll={readAll}",
                arguments = listOf(
                    navArgument("threadId") { type = NavType.LongType },
                    navArgument("draft") { type = NavType.StringType; defaultValue = "" },
                    navArgument("focus") { type = NavType.StringType; defaultValue = "" },
                    navArgument("category") { type = NavType.StringType; defaultValue = "" },
                    navArgument("readAll") { type = NavType.BoolType; defaultValue = false },
                ),
            ) { entry ->
                ConversationScreen(
                    vm = vm,
                    threadId = entry.arguments?.getLong("threadId") ?: 0,
                    initialDraft = entry.arguments?.getString("draft").orEmpty(),
                    onBack = { if (!nav.popBackStack()) finish() },
                    focus = entry.arguments?.getString("focus")?.ifEmpty { null },
                    category = entry.arguments?.getString("category")?.ifEmpty { null },
                    readAll = entry.arguments?.getBoolean("readAll") == true,
                )
            }
            composable(
                "group/{key}?focus={focus}&category={category}&readAll={readAll}",
                arguments = listOf(
                    navArgument("key") { type = NavType.StringType },
                    navArgument("focus") { type = NavType.StringType; defaultValue = "" },
                    navArgument("category") { type = NavType.StringType; defaultValue = "" },
                    navArgument("readAll") { type = NavType.BoolType; defaultValue = false },
                ),
            ) { entry ->
                ConversationScreen(
                    vm = vm,
                    threadId = -1,
                    groupKey = entry.arguments?.getString("key"),
                    initialDraft = "",
                    onBack = { if (!nav.popBackStack()) finish() },
                    focus = entry.arguments?.getString("focus")?.ifEmpty { null },
                    category = entry.arguments?.getString("category")?.ifEmpty { null },
                    readAll = entry.arguments?.getBoolean("readAll") == true,
                )
            }
            composable("new") {
                NewMessageScreen(vm, onBack = { nav.popBackStack() }, onOpenThread = { id ->
                    nav.navigate("thread/$id") { popUpTo("inbox") }
                })
            }
            composable("due") { org.jusapps.jusms.ui.DueScreen(vm, onOpenMessage = ::openAt) }
            composable("money") {
                org.jusapps.jusms.ui.MoneyScreen(vm, onOpenMessage = ::openAt, onOpenDue = {
                    nav.navigate("due") { popUpTo(nav.graph.findStartDestination().id) { saveState = true }; launchSingleTop = true; restoreState = true }
                })
            }
            composable("settings") {
                SettingsScreen(
                    // A tab: no back arrow.
                    vm, onBack = null,
                    onModels = { nav.navigate("models") },
                    onCategories = { nav.navigate("categories") },
                    onRules = { nav.navigate("rules") },
                    onBin = { nav.navigate("bin") },
                )
            }
            composable("models") { ModelsScreen(vm, onBack = { nav.popBackStack() }) }
            composable("categories") { CategoriesScreen(vm, onBack = { nav.popBackStack() }) }
            composable("rules") { RulesScreen(vm, onBack = { nav.popBackStack() }) }
            composable("bin") { org.jusapps.jusms.ui.RecycleBinScreen(vm, onBack = { nav.popBackStack() }) }
        }
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = onTab,
            enter = androidx.compose.animation.slideInVertically { it } + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.slideOutVertically { it } + androidx.compose.animation.fadeOut(),
            modifier = androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.BottomCenter),
        ) {
            org.jusapps.jusms.ui.AppNavigationBar(route, dueSoon, hazeState) { to ->
                nav.navigate(to) {
                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        }
        }
    }
}
