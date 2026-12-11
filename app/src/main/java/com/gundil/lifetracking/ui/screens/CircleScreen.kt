package com.gundil.lifetracking.ui.screens

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gundil.lifetracking.R
import com.gundil.lifetracking.ui.MainViewModel

@Composable
fun CircleScreen(vm: MainViewModel) {
    val circle by vm.circle.collectAsState()
    val members by vm.members.collectAsState()
    val busy by vm.busy.collectAsState()
    var newName by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        circle?.let { c ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(c.name, style = MaterialTheme.typography.titleLarge)
                    Text("${members.size} member(s)")
                    Text("Invite code", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.labelLarge)
                    Text(c.inviteCode, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 32.sp, letterSpacing = 6.sp)
                    Row {
                        TextButton(onClick = {
                            val text = context.getString(R.string.invite_message, c.name, c.inviteCode)
                            context.startActivity(Intent.createChooser(
                                Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Invite to circle"))
                        }) { Icon(Icons.Filled.Share, null); Text(" Share invite") }
                        TextButton(onClick = { vm.leaveCircle() }) { Text("Leave circle") }
                    }
                }
            }
        }

        HorizontalDivider()
        Text("Join a circle", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(code, { code = it.uppercase().take(8) }, Modifier.fillMaxWidth(), label = { Text("Invite code") }, singleLine = true)
        Button(onClick = { vm.joinCircle(code); code = "" }, enabled = !busy && code.length >= 6, modifier = Modifier.fillMaxWidth()) { Text("Join") }

        HorizontalDivider()
        Text("Create a new circle", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(newName, { newName = it }, Modifier.fillMaxWidth(), label = { Text("Circle name (e.g. Family)") }, singleLine = true)
        OutlinedButton(onClick = { vm.createCircle(newName.trim()); newName = "" }, enabled = !busy && newName.isNotBlank(),
            modifier = Modifier.fillMaxWidth()) { Text("Create") }
    }
}
