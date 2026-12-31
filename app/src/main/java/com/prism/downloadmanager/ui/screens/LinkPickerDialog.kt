package com.prism.downloadmanager.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.prism.downloadmanager.data.GrabbedLink
import com.prism.downloadmanager.ui.components.CategoryIconTile
import com.prism.downloadmanager.ui.theme.LocalPrismColors

/**
 * Reusable link picker dialog for .txt imports, batch URL expansion, and Site Grabber.
 * Includes Range Select (touch equivalent of Prism v1.4.5 Shift+click selection!).
 */
@Composable
fun LinkPickerDialog(
    title: String,
    links: List<GrabbedLink>,
    onConfirm: (List<GrabbedLink>) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalPrismColors.current
    val selectedFlags = remember(links) {
        mutableStateListOf<Boolean>().apply {
            links.forEach { add(it.selected || links.size <= 15) }
        }
    }
    var rangeMode by remember { mutableStateOf(false) }
    var rangeAnchor by remember { mutableIntStateOf(-1) }

    val selectedCount = selectedFlags.count { it }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.84f)
                .clip(RoundedCornerShape(20.dp))
                .background(colors.surfaceRaised)
                .border(1.dp, colors.borderStrong, RoundedCornerShape(20.dp))
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text("${links.size} links found • $selectedCount selected", color = colors.textTertiary, fontSize = 11.sp)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, "Close", tint = colors.textSecondary)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TextButton(onClick = {
                    val all = selectedCount == links.size
                    for (i in selectedFlags.indices) selectedFlags[i] = !all
                }) {
                    Icon(Icons.Rounded.SelectAll, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (selectedCount == links.size) "Clear All" else "Select All", fontSize = 12.sp)
                }

                TextButton(onClick = {
                    rangeMode = !rangeMode
                    rangeAnchor = -1
                }) {
                    Text(
                        text = if (rangeMode) {
                            if (rangeAnchor < 0) "Range: Tap start" else "Range: Tap end (#${rangeAnchor + 1})"
                        } else "Range Select",
                        color = if (rangeMode) colors.accent else colors.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = if (rangeMode) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(links) { idx, link ->
                    val checked = selectedFlags.getOrElse(idx) { false }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (checked) colors.accentSoft else colors.surfaceSunken)
                            .border(
                                1.dp,
                                if (rangeAnchor == idx) colors.accent else if (checked) colors.accent.copy(alpha = 0.35f) else colors.borderSubtle,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable {
                                if (rangeMode) {
                                    if (rangeAnchor < 0) {
                                        rangeAnchor = idx
                                    } else {
                                        val start = minOf(rangeAnchor, idx)
                                        val end = maxOf(rangeAnchor, idx)
                                        val targetState = !selectedFlags[idx]
                                        for (i in start..end) selectedFlags[i] = targetState
                                        rangeAnchor = -1
                                        rangeMode = false
                                    }
                                } else {
                                    selectedFlags[idx] = !checked
                                }
                            }
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = checked, onCheckedChange = { selectedFlags[idx] = it })
                        CategoryIconTile(link.categoryId, size = 32.dp)
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(link.label, color = colors.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(link.url, color = colors.textTertiary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                    Text("Cancel")
                }
                Button(
                    onClick = {
                        val picked = links.filterIndexed { i, _ -> selectedFlags.getOrElse(i) { false } }
                        onConfirm(picked)
                    },
                    enabled = selectedCount > 0,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accentSolid, contentColor = colors.onAccent),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Add $selectedCount", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
