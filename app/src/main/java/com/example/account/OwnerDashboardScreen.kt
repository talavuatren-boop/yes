package com.example.account

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.StudioTheme
import kotlinx.coroutines.launch

private enum class OwnerTab(val label: String) {
    OVERVIEW("Overview"),
    USERS("Users"),
    ADMINS("Admins"),
    PAYMENTS("Payments"),
    LOGS("Audit Logs"),
    CONFIG("Config")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OwnerDashboardScreen(
    onBack: () -> Unit
) {
    val c = StudioTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember(context) { OwnerAdminRepository(context) }

    var snapshot by remember { mutableStateOf(OwnerDashboardSnapshot(databaseId = repo.databaseId)) }
    var loading by remember { mutableStateOf(true) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var activeTab by remember { mutableStateOf(OwnerTab.OVERVIEW) }
    var searchQuery by remember { mutableStateOf("") }
    var editingUser by remember { mutableStateOf<UserCloudProfile?>(null) }

    fun reload(forceRefresh: Boolean = false) {
        scope.launch {
            loading = true
            snapshot = repo.loadDashboardSnapshot(forceRefresh)
            loading = false
        }
    }

    LaunchedEffect(Unit) { reload(false) }

    Scaffold(
        containerColor = c.bg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = c.surface),
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("owner_dash_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = c.textPrimary)
                    }
                },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Owner & Admin Console", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        RoleBadge(snapshot.verifiedRole)
                    }
                },
                actions = {
                    IconButton(onClick = { reload(forceRefresh = true) }, modifier = Modifier.testTag("owner_dash_refresh_button")) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh Role & Data", tint = c.secondary)
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (feedback != null) {
                Surface(
                    color = c.surfaceElevated,
                    border = BorderStroke(0.8.dp, c.secondary.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(feedback.orEmpty(), style = MaterialTheme.typography.labelSmall, color = c.secondary, modifier = Modifier.weight(1f))
                        TextButton(onClick = { feedback = null }) { Text("Dismiss") }
                    }
                }
            }

            if (loading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = c.secondary)
                }
            } else if (!snapshot.verifiedRole.isPrivileged) {
                // Honest unprovisioned / non-privileged state — NEVER fakes an OWNER account!
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    LocalOwnerVaultCard(onNotify = { feedback = it })

                    Surface(
                        color = c.surfaceElevated,
                        border = BorderStroke(1.dp, c.warning.copy(alpha = 0.55f)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Outlined.Shield, contentDescription = null, tint = c.warning)
                                Text("Verified OWNER Role Not Active", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            }
                            Text(
                                text = "For security, no OWNER email/password is hardcoded and the first registered user is never auto-promoted. Current role: ${snapshot.verifiedRole.displayName}.",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textSecondary
                            )
                            if (snapshot.currentUid.isNotBlank()) {
                                Text("Your Verified Firebase UID:", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                                Surface(color = c.bg, shape = RoundedCornerShape(6.dp), modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = snapshot.currentUid,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        color = c.secondary,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            } else {
                                Text(
                                    text = "Sign in with Google first inside Account & Plans to inspect your verified UID.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = c.warning
                                )
                            }
                        }
                    }

                    Surface(
                        color = c.surface,
                        border = BorderStroke(0.8.dp, c.border),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Initial Server-Side Provisioning", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                text = "1. Download a Firebase Service Account key outside this repository.\n" +
                                    "2. Run the trusted Admin SDK CLI:\n" +
                                    "   node admin-provisioning/provision_owner.mjs \\\n" +
                                    "     --uid \"${snapshot.currentUid.ifBlank { "<YOUR_UID>" }}\" \\\n" +
                                    "     --db \"${snapshot.databaseId}\"\n" +
                                    "3. Sign out and sign back in to refresh your Firebase Auth Custom Claim, then tap Refresh above.",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = c.textSecondary
                            )
                        }
                    }
                }
            } else {
                // Verified OWNER / ADMIN Console
                ScrollableTabRow(
                    selectedTabIndex = OwnerTab.entries.indexOf(activeTab),
                    containerColor = Color.Transparent,
                    contentColor = c.secondary,
                    edgePadding = 0.dp
                ) {
                    OwnerTab.entries.forEach { tab ->
                        Tab(
                            selected = activeTab == tab,
                            onClick = { activeTab = tab },
                            text = { Text(tab.label) },
                            modifier = Modifier.testTag("owner_tab_${tab.name.lowercase()}")
                        )
                    }
                }

                when (activeTab) {
                    OwnerTab.OVERVIEW -> {
                        val free = snapshot.users.count { it.subscriptionTier == "FREE" }
                        val basic = snapshot.users.count { it.subscriptionTier == "BASIC" }
                        val pro = snapshot.users.count { it.subscriptionTier == "PRO" }
                        val ultra = snapshot.users.count { it.subscriptionTier == "ULTRA" }
                        val activeSubs = snapshot.users.count {
                            it.subscriptionTier != "FREE" && it.subscriptionStatus == "ACTIVE"
                        }
                        Column(
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                MetricCard("Total Users", "${snapshot.users.size}", c.textPrimary, Modifier.weight(1f))
                                MetricCard("Active Paid", "$activeSubs", c.secondary, Modifier.weight(1f))
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                MetricCard("Free", "$free", c.textMuted, Modifier.weight(1f))
                                MetricCard("Basic", "$basic", c.textSecondary, Modifier.weight(1f))
                                MetricCard("Pro", "$pro", c.primary, Modifier.weight(1f))
                                MetricCard("Ultra", "$ultra", c.secondary, Modifier.weight(1f))
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                MetricCard("Admins", "${snapshot.admins.size}", c.primary, Modifier.weight(1f))
                                MetricCard("Payments/Grants", "${snapshot.payments.size}", c.success, Modifier.weight(1f))
                            }
                            if (snapshot.error != null) {
                                Text(snapshot.error.orEmpty(), color = c.error, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }

                    OwnerTab.USERS -> {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            label = { Text("Search users by name, email, or UID") },
                            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("owner_user_search_input")
                        )
                        val filtered = snapshot.users.filter {
                            val q = searchQuery.trim().lowercase()
                            q.isEmpty() || it.email.lowercase().contains(q) ||
                                it.displayName.lowercase().contains(q) ||
                                it.userId.lowercase().contains(q)
                        }
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(filtered, key = { it.userId }) { u ->
                                Surface(
                                    color = c.surfaceElevated,
                                    border = BorderStroke(0.7.dp, c.border),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(u.displayName.ifBlank { "Pianist" }, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                            Text(u.email.ifBlank { u.userId }, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                                            Text(
                                                "${u.subscriptionTier} · ${u.subscriptionStatus}${if (u.isLifetime) " · Lifetime" else ""}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = c.secondary
                                            )
                                        }
                                        Button(
                                            onClick = { editingUser = u },
                                            shape = RoundedCornerShape(6.dp),
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) {
                                            Text("Manage")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    OwnerTab.ADMINS -> {
                        if (snapshot.verifiedRole != UserRole.OWNER) {
                            Text("Only verified OWNER accounts can promote or remove Admins.", color = c.warning, style = MaterialTheme.typography.bodySmall)
                        } else {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(snapshot.admins, key = { it.userId }) { adm ->
                                    Surface(
                                        color = c.surfaceElevated,
                                        border = BorderStroke(0.8.dp, c.primary.copy(alpha = 0.45f)),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(adm.displayName.ifBlank { adm.email }, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                                Text(adm.email.ifBlank { adm.userId }, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    scope.launch {
                                                        val res = repo.revokeAdminRole(adm.userId, adm.email)
                                                        feedback = if (res.isSuccess) "Removed ADMIN from ${adm.email}" else "Error: ${res.exceptionOrNull()?.message}"
                                                        reload(false)
                                                    }
                                                },
                                                modifier = Modifier.heightIn(min = 48.dp)
                                            ) {
                                                Text("Remove")
                                            }
                                        }
                                    }
                                }
                                if (snapshot.admins.isEmpty()) {
                                    item {
                                        Text("No Admins assigned yet. Promote a user from the Users tab.", color = c.textMuted, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }

                    OwnerTab.PAYMENTS -> {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(snapshot.payments, key = { it.id.ifBlank { it.userId + it.tier } }) { p ->
                                Surface(
                                    color = c.surfaceElevated,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("${p.tier} · ${p.source}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                            Text(p.userEmail.ifBlank { p.userId }, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                                            if (p.note.isNotBlank()) Text(p.note, style = MaterialTheme.typography.labelSmall, color = c.textSecondary)
                                        }
                                        Text(
                                            text = if (p.amountCents == 0L) p.status else "$${"%.2f".format(p.amountCents / 100.0)}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = c.secondary
                                        )
                                    }
                                }
                            }
                            if (snapshot.payments.isEmpty()) {
                                item { Text("No payments or complimentary grants recorded yet.", color = c.textMuted) }
                            }
                        }
                    }

                    OwnerTab.LOGS -> {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(snapshot.auditLogs, key = { it.id.ifBlank { it.action + it.targetUid } }) { log ->
                                Surface(
                                    color = c.surfaceElevated,
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("${log.actorRole} · ${log.action}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = c.secondary)
                                        Text(log.detail, style = MaterialTheme.typography.labelSmall, color = c.textPrimary)
                                        Text("actor=${log.actorUid} → target=${log.targetUid}", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                                    }
                                }
                            }
                            if (snapshot.auditLogs.isEmpty()) {
                                item { Text("No audit events recorded yet.", color = c.textMuted) }
                            }
                        }
                    }

                    OwnerTab.CONFIG -> {
                        var cfg by remember(snapshot.systemConfig) { mutableStateOf(snapshot.systemConfig) }
                        val canEdit = snapshot.verifiedRole == UserRole.OWNER
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            ConfigToggleRow("Allow New Registrations", cfg.allowNewRegistrations, canEdit) { cfg = cfg.copy(allowNewRegistrations = it) }
                            ConfigToggleRow("Maintenance Mode", cfg.maintenanceMode, canEdit) { cfg = cfg.copy(maintenanceMode = it) }
                            ConfigToggleRow("Enable 3D Performance Studio", cfg.enable3dPerformanceStudio, canEdit) { cfg = cfg.copy(enable3dPerformanceStudio = it) }
                            ConfigToggleRow("Enable External OMR Backend", cfg.enableExternalOmr, canEdit) { cfg = cfg.copy(enableExternalOmr = it) }
                            Button(
                                onClick = {
                                    scope.launch {
                                        val res = repo.updateSystemConfig(cfg)
                                        feedback = if (res.isSuccess) "System configuration saved & audited." else "Error: ${res.exceptionOrNull()?.message}"
                                        reload(false)
                                    }
                                },
                                enabled = canEdit,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            ) {
                                Text(if (canEdit) "Save Configuration" else "OWNER Required to Edit")
                            }
                        }
                    }
                }
            }
        }
    }

    // Manage User Subscription & Admin Promotion Dialog
    val target = editingUser
    if (target != null) {
        var tier by remember(target.userId) { mutableStateOf(SubscriptionTier.fromCode(target.subscriptionTier)) }
        var status by remember(target.userId) { mutableStateOf(SubscriptionStatus.fromCode(target.subscriptionStatus)) }
        var isLifetime by remember(target.userId) { mutableStateOf(target.isLifetime) }
        var note by remember(target.userId) { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { editingUser = null },
            title = { Text("Manage ${target.displayName.ifBlank { target.email }}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Subscription Tier", style = MaterialTheme.typography.labelSmall)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SubscriptionTier.entries.forEach { t ->
                            FilterChip(selected = tier == t, onClick = { tier = t }, label = { Text(t.displayName) })
                        }
                    }
                    Text("Status", style = MaterialTheme.typography.labelSmall)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SubscriptionStatus.entries.forEach { st ->
                            FilterChip(selected = status == st, onClick = { status = st }, label = { Text(st.displayName) })
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Lifetime Access", style = MaterialTheme.typography.labelSmall)
                        Switch(checked = isLifetime, onCheckedChange = { isLifetime = it })
                    }
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("Audit note (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (snapshot.verifiedRole == UserRole.OWNER) {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    val res = repo.promoteUserToAdmin(target)
                                    feedback = if (res.isSuccess) "Promoted ${target.email} to ADMIN." else "Error: ${res.exceptionOrNull()?.message}"
                                    editingUser = null
                                    reload(false)
                                }
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) {
                            Text("Promote to ADMIN")
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        val expiry = if (isLifetime || tier == SubscriptionTier.FREE) 0L else System.currentTimeMillis() + 30L * 24L * 3600L * 1000L
                        val res = repo.grantOrUpdateSubscription(target, tier, status, isLifetime, expiry, note)
                        feedback = if (res.isSuccess) "Updated ${target.email} → ${tier.code} (${status.code})." else "Error: ${res.exceptionOrNull()?.message}"
                        editingUser = null
                        reload(false)
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingUser = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun RoleBadge(role: UserRole) {
    val c = StudioTheme.colors
    val bg = when (role) {
        UserRole.OWNER -> c.secondaryContainer
        UserRole.ADMIN -> c.primaryContainer
        UserRole.USER -> c.surfaceElevated
    }
    val fg = when (role) {
        UserRole.OWNER -> c.secondary
        UserRole.ADMIN -> c.primary
        UserRole.USER -> c.textMuted
    }
    Surface(color = bg, shape = RoundedCornerShape(50)) {
        Text(
            text = role.displayName.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun MetricCard(label: String, value: String, valueColor: Color, modifier: Modifier = Modifier) {
    val c = StudioTheme.colors
    Surface(
        color = c.surfaceElevated,
        border = BorderStroke(0.7.dp, c.border),
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = valueColor)
            Text(label, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
        }
    }
}

@Composable
private fun ConfigToggleRow(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    val c = StudioTheme.colors
    Surface(color = c.surfaceElevated, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = c.textPrimary)
            Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
        }
    }
}
