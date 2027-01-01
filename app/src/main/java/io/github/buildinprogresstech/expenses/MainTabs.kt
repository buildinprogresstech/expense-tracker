package io.github.buildinprogresstech.expenses

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The two tabs of the main bottom bar: Home and Planner (ADR 0032). */
enum class MainTab(val label: String, val tag: String) {
    HOME("Home", "tab-home"),
    PLANNER("Planner", "tab-planner"),
}

/** Bottom navigation bar with Home, a central raised Add button and Planner (ADR 0032). */
@Composable
fun AppBottomBar(selected: MainTab, onSelect: (MainTab) -> Unit, onAdd: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth()) {
        Surface(
            modifier = Modifier.padding(top = 28.dp).fillMaxWidth(),
            color = colors.surfaceContainer,
            shadowElevation = 8.dp,
        ) {
            Row(Modifier.navigationBarsPadding().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
                BarItem(MainTab.HOME, R.drawable.ic_home, selected == MainTab.HOME, Modifier.weight(1f)) { onSelect(MainTab.HOME) }
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
                    Text(
                        "Add",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primary,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                BarItem(MainTab.PLANNER, R.drawable.ic_planner, selected == MainTab.PLANNER, Modifier.weight(1f)) { onSelect(MainTab.PLANNER) }
            }
        }
        Surface(
            onClick = onAdd,
            shape = CircleShape,
            color = colors.primary,
            contentColor = colors.onPrimary,
            shadowElevation = 6.dp,
            modifier = Modifier.align(Alignment.TopCenter).size(60.dp).testTag("tab-add"),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painterResource(R.drawable.ic_add),
                    contentDescription = "Add an expense",
                    modifier = Modifier.size(30.dp),
                )
            }
        }
    }
}

/** One selectable tab slot in [AppBottomBar], with a pill highlight behind its icon. */
@Composable
private fun BarItem(tab: MainTab, icon: Int, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxHeight().selectable(selected, onClick = onClick, role = Role.Tab).testTag(tab.tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(56.dp, 30.dp).background(
                if (selected) colors.primaryContainer else Color.Transparent,
                RoundedCornerShape(15.dp),
            ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(icon),
                contentDescription = null,
                tint = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
            )
        }
        Text(
            tab.label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) colors.onSurface else colors.onSurfaceVariant,
        )
    }
}

/** The three ways to add an expense: scan with the camera, pick a photo/PDF, or type it in (ADR 0032). */
@Composable
fun AddSheetContent(onScan: () -> Unit, onPick: () -> Unit, onType: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "Add an expense",
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
        )
        AddRow(R.drawable.ic_scan, "Scan a receipt", "Take a photo with the camera", "add-scan", onScan)
        AddRow(R.drawable.ic_image, "Choose a photo or PDF", "From your gallery or files", "add-pick", onPick)
        AddRow(R.drawable.ic_edit, "Type it in", "No receipt: amount, merchant, category", "add-type", onType)
    }
}

/** One tappable option row in [AddSheetContent]. */
@Composable
private fun AddRow(icon: Int, title: String, subtitle: String, tag: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surfaceContainerLowest)
            .clickable(onClick = onClick)
            .testTag(tag)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(40.dp).background(colors.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), contentDescription = null, tint = colors.primary)
        }
        Column {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, fontSize = 12.sp, color = Muted)
        }
    }
}

/** Modal bottom sheet wrapping [AddSheetContent] for the bottom bar's Add button (ADR 0032). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddSheet(onScan: () -> Unit, onPick: () -> Unit, onType: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        // The sheet is its own window, so its tags need their own testTagsAsResourceId for Maestro.
        Column(Modifier.navigationBarsPadding().semantics { testTagsAsResourceId = true }) {
            AddSheetContent(onScan, onPick, onType)
        }
    }
}

/**
 * Hosts the selected tab above [AppBottomBar], keeping each tab's saved state under [states].
 * [states] must outlive this composable (AppRoot holds it), so a tab keeps its state under a pushed screen (ADR 0032).
 */
@Composable
fun MainTabsContent(
    tab: MainTab,
    onSelect: (MainTab) -> Unit,
    onAdd: () -> Unit,
    states: SaveableStateHolder,
    home: @Composable () -> Unit,
    planner: @Composable () -> Unit,
) {
    Scaffold(
        bottomBar = { AppBottomBar(tab, onSelect, onAdd) },
        contentWindowInsets = WindowInsets(0),
    ) { inner ->
        Box(Modifier.fillMaxSize().padding(inner).consumeWindowInsets(inner)) {
            states.SaveableStateProvider(tab.name) {
                when (tab) {
                    MainTab.HOME -> home()
                    MainTab.PLANNER -> planner()
                }
            }
        }
    }
}
