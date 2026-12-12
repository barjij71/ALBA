package com.alba.assistant.ui.notifications

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.alba.assistant.R
import com.alba.assistant.notify.AlbaNotificationListener
import com.alba.assistant.notify.CapturedNotification
import com.alba.assistant.notify.NotificationLedger
import com.alba.assistant.notify.NotificationStore
import com.alba.assistant.notify.NotificationTriage
import com.alba.assistant.ui.common.surfaceBlock
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * The Notifications destination (Phase 12): what landed in
 * his shade, triaged by her deterministic rules — money,
 * codes, deliveries, messages, promos — with the scam
 * shield's flags in plain sight and the month's spending
 * summed from bank notifications. Everything shown here
 * lives only on this phone.
 */
@Composable
fun NotificationsScreen(
    onOpenTasks: () -> Unit,
    onOpenAutomations: () -> Unit,
) {
    val context = LocalContext.current
    val store = remember { NotificationStore(context) }
    var accessEnabled by remember {
        mutableStateOf(AlbaNotificationListener.isEnabled(context))
    }
    var entries by remember { mutableStateOf(store.recent(100)) }

    // Returning from the system settings grant must refresh
    // both the access state and the record.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                accessEnabled = AlbaNotificationListener.isEnabled(context)
                entries = store.recent(100)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // While he watches this screen, new arrivals appear on
    // their own — the record is a small local read.
    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(3_000)
            accessEnabled = AlbaNotificationListener.isEnabled(context)
            entries = store.recent(100)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
    ) {
        Text(
            text = stringResource(R.string.nav_notifications),
            style = MaterialTheme.typography.headlineSmall,
        )
        com.alba.assistant.ui.common.NeonMatteTabs(
            labels = listOf(
                stringResource(R.string.nav_tasks),
                stringResource(R.string.nav_automations),
                stringResource(R.string.nav_notifications),
            ),
            selected = 2,
            onSelect = {
                when (it) {
                    0 -> onOpenTasks()
                    1 -> onOpenAutomations()
                }
            },
            modifier = Modifier.padding(top = 14.dp),
        )
        Text(
            text = stringResource(R.string.notifications_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            modifier = Modifier.padding(top = 8.dp),
        )

        if (!accessEnabled) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp)
                    .surfaceBlock(radius = 18.dp)
                    .padding(16.dp),
            ) {
                Text(
                    text = stringResource(R.string.notifications_access_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = stringResource(R.string.notifications_access_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
                    modifier = Modifier.padding(top = 6.dp),
                )
                Button(
                    onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
                        )
                    },
                    modifier = Modifier.padding(top = 12.dp),
                ) {
                    Text(stringResource(R.string.notifications_access_grant))
                }
            }
        }

        val now = Calendar.getInstance()
        val totals = NotificationLedger.monthTotals(
            entries,
            now.get(Calendar.YEAR),
            now.get(Calendar.MONTH) + 1,
        )
        if (totals.movements > 0) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp)
                    .surfaceBlock(radius = 18.dp)
                    .padding(16.dp),
            ) {
                Text(
                    text = stringResource(R.string.notifications_expenses_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = stringResource(
                        R.string.notifications_expenses_line,
                        "%.2f".format(totals.outgoing),
                        "%.2f".format(totals.incoming),
                        totals.movements,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }

        if (entries.isEmpty()) {
            Text(
                text = stringResource(R.string.notifications_empty),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 24.dp),
            )
        }

        val groups = listOf(
            NotificationTriage.Category.MONEY to R.string.notify_cat_money,
            NotificationTriage.Category.CODE to R.string.notify_cat_code,
            NotificationTriage.Category.DELIVERY to R.string.notify_cat_delivery,
            NotificationTriage.Category.MESSAGE to R.string.notify_cat_message,
            NotificationTriage.Category.PROMO to R.string.notify_cat_promo,
            NotificationTriage.Category.OTHER to R.string.notify_cat_other,
        )
        groups.forEach { (category, labelRes) ->
            val inGroup = entries.filter { it.category == category }
            if (inGroup.isEmpty()) return@forEach
            Text(
                text = "${stringResource(labelRes)} (${inGroup.size})",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 20.dp, bottom = 4.dp),
            )
            inGroup.forEach { entry -> NotificationRow(entry) }
        }

        if (entries.isNotEmpty()) {
            OutlinedButton(
                onClick = {
                    store.clear()
                    entries = emptyList()
                },
                modifier = Modifier.padding(top = 24.dp),
            ) {
                Text(stringResource(R.string.notifications_clear))
            }
        }
    }
}

@Composable
private fun NotificationRow(entry: CapturedNotification) {
    val timeFormat = remember {
        SimpleDateFormat("d MMM HH:mm", Locale.getDefault())
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .surfaceBlock(radius = 18.dp)
            .padding(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = categoryIcon(entry.category),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = entry.appLabel,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = timeFormat.format(Date(entry.timestampMs)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                )
            }
            val body = listOf(entry.title, entry.text)
                .filter { it.isNotBlank() }
                .joinToString(" — ")
            if (body.isNotBlank()) {
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            entry.expense?.let { expense ->
                Text(
                    text = (if (expense.incoming) "+" else "−") +
                        "%.2f %s".format(expense.amount, expense.currency),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (expense.incoming) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            if (entry.scamFlags.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                    val flagLabels = entry.scamFlags.map { flag ->
                        stringResource(flagLabelRes(flag))
                    }
                    Text(
                        text = stringResource(R.string.notify_flag_warning) +
                            " · " + flagLabels.joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
        }
    }
}

private fun categoryIcon(category: NotificationTriage.Category): ImageVector =
    when (category) {
        NotificationTriage.Category.MONEY -> Icons.Filled.AccountBalanceWallet
        NotificationTriage.Category.CODE -> Icons.Filled.VpnKey
        NotificationTriage.Category.DELIVERY -> Icons.Filled.LocalShipping
        NotificationTriage.Category.MESSAGE -> Icons.Filled.ChatBubble
        NotificationTriage.Category.PROMO -> Icons.Filled.LocalOffer
        NotificationTriage.Category.OTHER -> Icons.Filled.Notifications
    }

private fun flagLabelRes(flag: String): Int = when (flag) {
    "short_link" -> R.string.notify_flag_short_link
    "credential_ask" -> R.string.notify_flag_credential_ask
    "prize" -> R.string.notify_flag_prize
    "urgency_money" -> R.string.notify_flag_urgency_money
    else -> R.string.notify_flag_warning
}
