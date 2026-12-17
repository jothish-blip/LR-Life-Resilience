package com.example.features.identity

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.core.design.LrPrimaryButton
import com.example.core.design.LrTopBar
import com.example.domain.analysis.IdentityAnalyzer
import com.example.ui.theme.LocalLrColors

@Composable
fun IdentitySafetyScreen(
    checklistStates: Map<String, Boolean>,
    onToggleChecklist: (String, String, Boolean) -> Unit,
    onAnalyzeLoginAlert: () -> Unit,
    onBack: () -> Unit
) {
    val colors = LocalLrColors.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.primaryBackground),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
        ) {
            LrTopBar(title = "Identity and account safety", onBack = onBack)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colors.secondaryBackground,
                    border = BorderStroke(1.dp, colors.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "Received a suspicious login or password-reset alert?",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.primaryText
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "LR never asks for passwords or codes and cannot access your external account sessions directly.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        LrPrimaryButton(
                            text = "Analyze a login alert",
                            onClick = onAnalyzeLoginAlert,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                IdentityAnalyzer.checklists.forEach { template ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = template.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.primaryText
                        )
                        Text(
                            text = template.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText
                        )
                        template.items.forEach { (itemId, description) ->
                            val checked = checklistStates["${template.checklistId}:$itemId"] == true
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clickable { onToggleChecklist(template.checklistId, itemId, !checked) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { onToggleChecklist(template.checklistId, itemId, it) },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = colors.primaryButton,
                                        checkmarkColor = colors.primaryButtonText,
                                        uncheckedColor = colors.mutedText
                                    )
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = description,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.primaryText
                                )
                            }
                        }
                        HorizontalDivider(thickness = 1.dp, color = colors.border)
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}
