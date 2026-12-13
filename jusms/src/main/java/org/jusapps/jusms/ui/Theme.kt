package org.jusapps.jusms.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.GppMaybe
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Label
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.SyncAlt
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * Calm minimalism: neutral surfaces, one indigo accent used only for what's
 * actionable or selected, and categories told apart by icon and name, never
 * by colour alone. Text colours meet WCAG AA contrast on their surfaces in
 * both themes. Fixed colours rather than wallpaper-derived ones, so the app
 * looks the same, and stays legible, on every phone.
 */

private val Light = lightColorScheme(
    primary = Color(0xFF3446C2),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE4E8FF),
    onPrimaryContainer = Color(0xFF14207A),
    secondary = Color(0xFF545A70),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE6E8F0),
    onSecondaryContainer = Color(0xFF1C2033),
    background = Color(0xFFF8F8FA),
    onBackground = Color(0xFF1A1B1F),
    surface = Color(0xFFF8F8FA),
    onSurface = Color(0xFF1A1B1F),
    surfaceVariant = Color(0xFFE9EAEE),
    onSurfaceVariant = Color(0xFF474A52),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF2F3F6),
    surfaceContainer = Color(0xFFEDEEF2),
    surfaceContainerHigh = Color(0xFFE7E8EC),
    surfaceContainerHighest = Color(0xFFE1E2E7),
    outline = Color(0xFF7A7D85),
    outlineVariant = Color(0xFFD7D9DF),
    error = Color(0xFFB3261E),
    onError = Color.White,
    // Every role set, so nothing falls back to Material's stock purple.
    tertiary = Color(0xFF2F6670),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD3ECF0),
    onTertiaryContainer = Color(0xFF0F3A41),
    errorContainer = Color(0xFFFCE4E2),
    onErrorContainer = Color(0xFF5C1210),
    inverseSurface = Color(0xFF2F3036),
    inverseOnSurface = Color(0xFFF1F1F4),
    inversePrimary = Color(0xFFB4C0FF),
    surfaceTint = Color(0xFF3446C2),
    surfaceBright = Color(0xFFF8F8FA),
    surfaceDim = Color(0xFFD9DADF),
    scrim = Color.Black,
)

private val Dark = darkColorScheme(
    primary = Color(0xFFB4C0FF),
    onPrimary = Color(0xFF14207A),
    primaryContainer = Color(0xFF2B3A9E),
    onPrimaryContainer = Color(0xFFE4E8FF),
    secondary = Color(0xFFBEC2D6),
    onSecondary = Color(0xFF282C3E),
    secondaryContainer = Color(0xFF353A4E),
    onSecondaryContainer = Color(0xFFDDE0EE),
    background = Color(0xFF111215),
    onBackground = Color(0xFFE4E4E8),
    surface = Color(0xFF111215),
    onSurface = Color(0xFFE4E4E8),
    surfaceVariant = Color(0xFF2A2C31),
    onSurfaceVariant = Color(0xFFC2C5CD),
    surfaceContainerLowest = Color(0xFF0C0D0F),
    surfaceContainerLow = Color(0xFF17181B),
    surfaceContainer = Color(0xFF1C1D21),
    surfaceContainerHigh = Color(0xFF26282E),
    surfaceContainerHighest = Color(0xFF33353C),
    outline = Color(0xFF8C8F97),
    outlineVariant = Color(0xFF41434A),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    tertiary = Color(0xFF94D0DA),
    onTertiary = Color(0xFF0F3A41),
    tertiaryContainer = Color(0xFF1F4C54),
    onTertiaryContainer = Color(0xFFD3ECF0),
    errorContainer = Color(0xFF5C1A17),
    onErrorContainer = Color(0xFFFCE4E2),
    inverseSurface = Color(0xFFE4E4E8),
    inverseOnSurface = Color(0xFF2F3036),
    inversePrimary = Color(0xFF3446C2),
    surfaceTint = Color(0xFFB4C0FF),
    surfaceBright = Color(0xFF37383D),
    surfaceDim = Color(0xFF111215),
    scrim = Color.Black,
)

/**
 * Inter, one variable font file for every weight. Scripts it doesn't cover
 * (Arabic, Devanagari, CJK, Thai...) fall back to the system's Noto fonts.
 */
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun inter(weight: Int) = androidx.compose.ui.text.font.Font(
    org.jusapps.jusms.R.font.inter,
    weight = FontWeight(weight),
    variationSettings = androidx.compose.ui.text.font.FontVariation.Settings(androidx.compose.ui.text.font.FontVariation.weight(weight)),
)

val AppFont = androidx.compose.ui.text.font.FontFamily(inter(400), inter(500), inter(600), inter(700))

/**
 * A golden type scale (see Golden.kt): sizes step by φ^¼, so every fourth
 * step is φ (1.618) times larger. Five for screens: 25.9 headline, 20.4
 * title (screens, dialogs), 16 primary (names, message text), 14.2
 * secondary (labels, buttons, menu items, descriptions), 12.6 meta (time,
 * category, sender ID); 33 and 42 only for the big figures in Money.
 * Reading text has about 1.5× line height, titles about √φ (1.27×).
 * Weight, not size, separates roles that share a size; screens never set
 * fontSize themselves.
 */
object TypeScale {
    const val META = 12.6f
    const val SECONDARY = 14.2f
    const val PRIMARY = 16f
    const val TITLE = 20.4f
    const val HEADLINE = 25.9f
    const val FIGURE = 33f
    const val HERO = 41.9f
}

private val AppTypography = Typography().let { t ->
    fun TextStyle.inter(size: Float, line: Float, weight: FontWeight, tracking: Double = 0.0) =
        copy(fontFamily = AppFont, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = tracking.sp)
    val s = TypeScale
    t.copy(
        // Display: Money's figures.
        displayLarge = t.displayLarge.inter(s.HERO, 52f, FontWeight.SemiBold, -0.8),
        displayMedium = t.displayMedium.inter(s.FIGURE, 42f, FontWeight.SemiBold, -0.6),
        displaySmall = t.displaySmall.inter(s.HEADLINE, 33f, FontWeight.SemiBold, -0.4),
        headlineLarge = t.headlineLarge.inter(s.HEADLINE, 33f, FontWeight.SemiBold, -0.4),
        headlineMedium = t.headlineMedium.inter(s.HEADLINE, 33f, FontWeight.SemiBold, -0.4),
        headlineSmall = t.headlineSmall.inter(s.TITLE, 26f, FontWeight.SemiBold, -0.2),
        titleLarge = t.titleLarge.inter(s.TITLE, 26f, FontWeight.SemiBold, -0.2),
        titleMedium = t.titleMedium.inter(s.PRIMARY, 22f, FontWeight.SemiBold, -0.1),
        titleSmall = t.titleSmall.inter(s.SECONDARY, 20f, FontWeight.SemiBold),
        bodyLarge = t.bodyLarge.inter(s.PRIMARY, 24f, FontWeight.Normal),
        bodyMedium = t.bodyMedium.inter(s.SECONDARY, 21f, FontWeight.Normal),
        bodySmall = t.bodySmall.inter(s.META, 18f, FontWeight.Normal, 0.1),
        labelLarge = t.labelLarge.inter(s.SECONDARY, 20f, FontWeight.Medium),
        labelMedium = t.labelMedium.inter(s.META, 16f, FontWeight.Medium, 0.1),
        labelSmall = t.labelSmall.inter(s.META, 16f, FontWeight.Medium, 0.1),
    )
}

/**
 * The app's own colours by purpose, all derived from the scheme above, so
 * light and dark stay one design. Screens take colours from here (or the
 * scheme), never their own hex values.
 */
@androidx.compose.runtime.Immutable
data class AppColors(
    /** Floating toolbars and menus: a raised surface of the current mode. */
    val toolbar: Color,
    val onToolbar: Color,
    /** The labelled main action's icon. */
    val toolbarAccent: Color,
    val danger: Color,
    /** Chat bubbles: the owner's, and everyone else's. */
    val bubbleMine: Color,
    val onBubbleMine: Color,
    val bubbleTheirs: Color,
    val onBubbleTheirs: Color,
    /** Picked messages and rows. */
    val picked: Color,
    val pickedTint: Color,
    val selectionBar: Color,
    val onSelectionBar: Color,
    /** A message found by search, briefly outlined. */
    val found: Color,
    /** Caution (not danger): link checks and the like. */
    val warning: Color,
    /** Swipe backgrounds: before the trigger point, past it, and past it for a destructive action. */
    val swipeIdle: Color,
    val onSwipeIdle: Color,
    val swipeArmed: Color,
    val onSwipeArmed: Color,
    val swipeDanger: Color,
    val onSwipeDanger: Color,
    /** Letter avatars: background and letter, picked by name. */
    val avatars: List<Pair<Color, Color>>,
    /** The colours a category can be given (the user's choice; none by default). */
    val categoryTones: List<CategoryTone>,
)

/**
 * One category colour: a tag's background and text, and the strong shade
 * for borders and a selected pill (with its text).
 */
data class CategoryTone(val name: String, val container: Color, val onContainer: Color, val strong: Color, val onStrong: Color)

// Ten hues, each tuned for light and dark (Material tone 90/10/40 light, 30/90/80/20 dark).
private fun categoryTones(dark: Boolean): List<CategoryTone> {
    fun t(name: String, l: LongArray, d: LongArray) = (if (dark) d else l).let {
        CategoryTone(name, Color(it[0]), Color(it[1]), Color(it[2]), Color(it[3]))
    }
    return listOf(
        t("Red", longArrayOf(0xFFFFDAD6, 0xFF410002, 0xFFBA1A1A, 0xFFFFFFFF), longArrayOf(0xFF93000A, 0xFFFFDAD6, 0xFFFFB4AB, 0xFF690005)),
        t("Orange", longArrayOf(0xFFFFDBC8, 0xFF331200, 0xFF9A4600, 0xFFFFFFFF), longArrayOf(0xFF763300, 0xFFFFDBC8, 0xFFFFB68B, 0xFF532200)),
        t("Amber", longArrayOf(0xFFFFE08B, 0xFF241A00, 0xFF755B00, 0xFFFFFFFF), longArrayOf(0xFF594400, 0xFFFFE08B, 0xFFEFC100, 0xFF3E2E00)),
        t("Green", longArrayOf(0xFFB7F397, 0xFF042100, 0xFF2E6B12, 0xFFFFFFFF), longArrayOf(0xFF145200, 0xFFB7F397, 0xFF9CD67D, 0xFF0B3900)),
        t("Teal", longArrayOf(0xFF9EF2E4, 0xFF00201C, 0xFF006A60, 0xFFFFFFFF), longArrayOf(0xFF005048, 0xFF9EF2E4, 0xFF82D5C8, 0xFF003731)),
        t("Cyan", longArrayOf(0xFFB7EAFF, 0xFF001F28, 0xFF006782, 0xFFFFFFFF), longArrayOf(0xFF004D62, 0xFFB7EAFF, 0xFF5DD5FC, 0xFF003545)),
        t("Blue", longArrayOf(0xFFD8E2FF, 0xFF001A43, 0xFF2559BD, 0xFFFFFFFF), longArrayOf(0xFF00419E, 0xFFD8E2FF, 0xFFAEC6FF, 0xFF002E70)),
        t("Indigo", longArrayOf(0xFFE0E0FF, 0xFF0D0A5C, 0xFF4A4BAE, 0xFFFFFFFF), longArrayOf(0xFF32338F, 0xFFE0E0FF, 0xFFC0C1FF, 0xFF1B1A77)),
        t("Purple", longArrayOf(0xFFF6D9FF, 0xFF2C0050, 0xFF7B2FA8, 0xFFFFFFFF), longArrayOf(0xFF61119A, 0xFFF6D9FF, 0xFFE7B3FF, 0xFF470071)),
        t("Pink", longArrayOf(0xFFFFD8E7, 0xFF3D0024, 0xFF9C2A68, 0xFFFFFFFF), longArrayOf(0xFF7E1351, 0xFFFFD8E7, 0xFFFFB0D0, 0xFF5E0039)),
    )
}

/** Each category as the user set it up (colour, label, outline), by name. */
val LocalCategoryColors = androidx.compose.runtime.compositionLocalOf<Map<String, org.jusapps.jusms.data.Category>> { emptyMap() }

/** Makes the categories' display choices (from the app's category list) available below. */
@Composable
fun CategoryColors(vm: AppViewModel, content: @Composable () -> Unit) {
    val categories by vm.categories.collectAsState()
    val byName = androidx.compose.runtime.remember(categories) { categories.associateBy { it.name } }
    androidx.compose.runtime.CompositionLocalProvider(LocalCategoryColors provides byName, content = content)
}

/** [category]'s colour, or null when the user gave it none. */
@Composable
fun categoryTone(category: String?): CategoryTone? =
    category?.let { LocalCategoryColors.current[it]?.color }?.let { AppTheme.colors.categoryTones.getOrNull(it) }

/** The outline for [category]'s inbox rows under "All": its colour, if it has one and the outline is on. */
@Composable
fun categoryOutline(category: String?): androidx.compose.ui.graphics.Color? =
    category?.let { LocalCategoryColors.current[it] }?.takeIf { it.showBorder }?.let { categoryTone(it.name)?.strong }

/** Whether [category]'s label shows on inbox rows under "All". */
@Composable
fun categoryLabelShown(category: String): Boolean =
    LocalCategoryColors.current[category]?.showLabel ?: (category != org.jusapps.jusms.data.Category.PERSONAL)

private fun appColors(c: androidx.compose.material3.ColorScheme, dark: Boolean) = AppColors(
    toolbar = c.surfaceContainerHighest,
    onToolbar = c.onSurface,
    toolbarAccent = c.primary,
    danger = c.error,
    bubbleMine = c.primary,
    onBubbleMine = c.onPrimary,
    bubbleTheirs = c.surfaceContainerHigh,
    onBubbleTheirs = c.onSurface,
    picked = c.primary,
    pickedTint = c.primary.copy(alpha = 0.12f),
    selectionBar = c.secondaryContainer,
    onSelectionBar = c.onSecondaryContainer,
    found = c.tertiary,
    warning = if (dark) Color(0xFFFFC46B) else Color(0xFF8A5300),
    swipeIdle = c.surfaceContainerHighest,
    onSwipeIdle = c.onSurfaceVariant,
    swipeArmed = c.primaryContainer,
    onSwipeArmed = c.onPrimaryContainer,
    swipeDanger = c.errorContainer,
    onSwipeDanger = c.onErrorContainer,
    avatars = listOf(
        c.primaryContainer to c.onPrimaryContainer,
        c.secondaryContainer to c.onSecondaryContainer,
        c.tertiaryContainer to c.onTertiaryContainer,
        c.surfaceContainerHighest to c.onSurface,
    ),
    categoryTones = categoryTones(dark),
)

private val LocalAppColors = androidx.compose.runtime.staticCompositionLocalOf { appColors(Light, dark = false) }

/** Where screens get the app's colours: `AppTheme.colors.toolbar`. */
object AppTheme {
    val colors: AppColors
        @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalAppColors.current
}

/** Material 3 Expressive's rounder shapes, with radii on the φ scale (Golden.kt). */
private val AppShapes = androidx.compose.material3.Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(Space.s),
    small = androidx.compose.foundation.shape.RoundedCornerShape(Space.m),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(Space.l),
    large = androidx.compose.foundation.shape.RoundedCornerShape(Space.xl),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(Space.xxl),
)

/**
 * Appearance options, both off by default (opt-in): pure black behind dark
 * mode (saves power on OLED screens), and colours from the wallpaper
 * (Material You, Android 12+). Compose state, so Settings applies at once.
 */
object ThemePrefs {
    private var loaded = false
    var pureBlack by androidx.compose.runtime.mutableStateOf(false); private set
    var wallpaperColors by androidx.compose.runtime.mutableStateOf(false); private set

    private fun prefs(context: android.content.Context) = context.getSharedPreferences("appearance", android.content.Context.MODE_PRIVATE)

    fun load(context: android.content.Context): ThemePrefs {
        if (!loaded) {
            val p = prefs(context)
            pureBlack = p.getBoolean("pure_black", false)
            wallpaperColors = p.getBoolean("wallpaper_colors", false)
            loaded = true
        }
        return this
    }

    fun setPureBlack(context: android.content.Context, on: Boolean) { pureBlack = on; prefs(context).edit().putBoolean("pure_black", on).apply() }
    fun setWallpaperColors(context: android.content.Context, on: Boolean) { wallpaperColors = on; prefs(context).edit().putBoolean("wallpaper_colors", on).apply() }

    /** Wallpaper colours need Android 12. */
    val wallpaperColorsSupported get() = android.os.Build.VERSION.SDK_INT >= 31
}

/** Dark mode on true black: the page goes black, the layers above keep their steps. */
private fun androidx.compose.material3.ColorScheme.onBlack() = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceDim = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0B0B0D),
    surfaceContainer = Color(0xFF131417),
    surfaceContainerHigh = Color(0xFF1C1D22),
    surfaceContainerHighest = Color(0xFF26282E),
)

/**
 * The app's design language: Material 3 Expressive (what Google Messages
 * and Android 16 use): rounder shapes, stronger contrast, bigger meta
 * text, floating elements that never cover what they act on. Built on the
 * stable Material 3 (its Expressive theme API isn't public there yet).
 * Light and dark come from the same definitions; the two opt-in
 * appearance options adjust them, nothing else does.
 */
@Composable
fun JusmsTheme(content: @Composable () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = androidx.compose.runtime.remember { ThemePrefs.load(context) }
    val dark = isSystemInDarkTheme()
    var scheme = when {
        prefs.wallpaperColors && ThemePrefs.wallpaperColorsSupported ->
            if (dark) androidx.compose.material3.dynamicDarkColorScheme(context) else androidx.compose.material3.dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    if (dark && prefs.pureBlack) scheme = scheme.onBlack()
    // The window behind the screens takes the page colour, so a fade or a
    // slow frame never shows a different colour through.
    val view = androidx.compose.ui.platform.LocalView.current
    val page = scheme.background
    androidx.compose.runtime.SideEffect {
        (view.context as? android.app.Activity)?.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(page.toArgb()))
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalAppColors provides appColors(scheme, dark)) {
        MaterialTheme(colorScheme = scheme, shapes = AppShapes, typography = AppTypography, content = content)
    }
}

/** One icon per category; custom categories share a label icon. */
fun categoryIcon(name: String?): ImageVector = when (name) {
    "Personal" -> Icons.Outlined.Person
    "OTP" -> Icons.Outlined.Key
    "Transactions" -> Icons.Outlined.SyncAlt
    "Bills" -> Icons.AutoMirrored.Outlined.ReceiptLong
    "Deliveries" -> Icons.Outlined.LocalShipping
    "Updates" -> Icons.Outlined.Info
    "Promotions" -> Icons.Outlined.Campaign
    "Spam" -> Icons.Outlined.GppMaybe
    else -> Icons.Outlined.Label
}

/**
 * Codes and IDs: the app's own font (so pills match), with a slashed zero
 * (0 vs O), fixed-width digits and a little tracking for reading aloud.
 */
val MonoCode = TextStyle(fontFamily = AppFont, fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp, fontFeatureSettings = "tnum, zero")

/**
 * Sizes for controls, scaled to the 14sp label text they sit beside, so
 * toolbars and menus stay compact and the same everywhere.
 */
object AppSize {
    /** Icons next to 14sp text (toolbars, menu items). */
    val icon = 18.dp
    /** One toolbar item, and a menu row. */
    val item = 36.dp
    /** The floating toolbar's height. */
    val bar = 40.dp
    /** Space between an icon and its label. */
    val iconGap = 8.dp
}
