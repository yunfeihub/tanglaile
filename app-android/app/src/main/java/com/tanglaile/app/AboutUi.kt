package com.tanglaile.app

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.tanglaile.app.data.Update
import kotlinx.coroutines.launch

// 关于我们：版本、检查更新、隐私说明、公众号（名字只藏在二维码里）
@Composable
internal fun AboutPage(
    version: String,
    updateInfo: Update.Info?,
    onBack: () -> Unit,
    onShowUpdate: () -> Unit,
    onFound: (Update.Info) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var checkMsg by remember { mutableStateOf<String?>(null) }
    val hasNew = updateInfo != null && Update.isNewer(updateInfo.version, version)

    Box(Modifier.fillMaxSize().background(Bg)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(top = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "‹ 返回",
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onBack)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Mid
                )
                Text(
                    "关于我们",
                    modifier = Modifier.weight(1f),
                    fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Mid,
                    letterSpacing = 2.sp, textAlign = TextAlign.Center
                )
                Spacer(Modifier.width(52.dp))
            }

            Column(Modifier.padding(horizontal = 18.dp).padding(top = 18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 自适应图标是 XML，painterResource 加载不了；用纸底 + 前景矢量拼出同一枚图标
                    Box(
                        Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFFEDEEE8)),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_launcher_foreground),
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(0.82f)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("糖来了", fontSize = 19.sp, fontWeight = FontWeight.Black, color = Ink)
                        Spacer(Modifier.height(2.dp))
                        Text("v$version · GPL-3.0", fontSize = 11.sp, color = Mid)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "隐私优先的服药提醒。记录只留在你自己的手机上。",
                    fontSize = 12.5.sp, color = Mid, lineHeight = 19.sp
                )

                Spacer(Modifier.height(16.dp))
                AboutCard {
                    Text("隐私", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Ink)
                    Spacer(Modifier.height(6.dp))
                    AboutLine("记录只写在本机的加密数据库里，没有账号，没有云端。")
                    AboutLine("检查更新只向 GitHub 读取版本号，不上传任何本机数据。")
                    AboutLine("备份文件由你自己的密码加密，别人解不开。")
                }

                Spacer(Modifier.height(12.dp))
                AboutCard {
                    Text("公众号", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Ink)
                    Spacer(Modifier.height(4.dp))
                    Text("关注公众号，获取最新防艾资讯。", fontSize = 11.5.sp, color = Mid)
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Image(
                            painter = painterResource(R.drawable.qr_wechat),
                            contentDescription = "公众号二维码",
                            modifier = Modifier.size(172.dp).clip(RoundedCornerShape(8.dp))
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "微信扫一扫",
                        modifier = Modifier.fillMaxWidth(),
                        fontSize = 10.5.sp, color = Faint, textAlign = TextAlign.Center
                    )
                }

                Spacer(Modifier.height(12.dp))
                AboutCard {
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !checking) {
                            // 已经发现新版本时，这一行直接开更新弹窗，而不是再查一遍
                            if (hasNew) onShowUpdate() else scope.launch {
                                checking = true
                                checkMsg = null
                                val info = Update.fetchLatest()
                                checking = false
                                checkMsg = when {
                                    info == null -> "没连上网络，稍后再试。"
                                    Update.isNewer(info.version, version) -> {
                                        onFound(info)
                                        "发现新版本 v${info.version}"
                                    }
                                    else -> "已是最新版本。"
                                }
                            }
                        },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("检查更新", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Ink)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                when {
                                    checking -> "正在检查…"
                                    checkMsg != null -> checkMsg!!
                                    hasNew -> "有新版本 v${updateInfo!!.version}"
                                    else -> "上次检查后 6 小时内不重复联网"
                                },
                                fontSize = 10.5.sp, color = Mid
                            )
                        }
                        Text(
                            if (hasNew) "更新 ›" else "检查 ›",
                            fontSize = 11.sp, fontWeight = FontWeight.Bold,
                            color = if (hasNew) Green else Mid
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x141D1D1A)))
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/yunfeihub/tanglaile"))
                            )
                        },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("源代码", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = Ink)
                            Spacer(Modifier.height(2.dp))
                            Text("github.com/yunfeihub/tanglaile", fontSize = 10.5.sp, color = Mid)
                        }
                        Text("打开 ›", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Mid)
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text(
                    "这个 App 不评判任何人。漏了就记上，数据不会骂你。",
                    modifier = Modifier.padding(horizontal = 4.dp),
                    fontSize = 10.5.sp, color = Mid, lineHeight = 17.sp
                )
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun AboutCard(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Paper)
            .padding(horizontal = 16.dp, vertical = 13.dp)
    ) { content() }
}

@Composable
private fun AboutLine(text: String) {
    Text(
        "· $text",
        fontSize = 11.sp, color = Mid, lineHeight = 18.sp
    )
    Spacer(Modifier.height(2.dp))
}

// 新版本提示：每个版本最多弹一次；稍后只留「关于我们」上的小红点
@Composable
internal fun UpdatePrompt(info: Update.Info, current: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    var failed by remember { mutableStateOf(false) }

    // 点外面或按返回也算「稍后」：同一版本不再弹，红点留在关于入口
    Dialog(onDismissRequest = {
        if (!downloading) {
            Update.dismiss(context, info.version)
            onDismiss()
        }
    }) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Paper)
                .padding(horizontal = 22.dp, vertical = 20.dp)
        ) {
            Text("有新版本", fontSize = 18.sp, fontWeight = FontWeight.Black, color = Ink)
            Spacer(Modifier.height(4.dp))
            Text("v${info.version} · 你现在是 v$current", fontSize = 11.5.sp, color = Mid)
            if (info.notes.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    info.notes.trim().take(500),
                    fontSize = 11.5.sp, color = Mid, lineHeight = 18.sp
                )
            }
            Spacer(Modifier.height(16.dp))
            if (downloading) {
                Text(
                    if (progress > 0f) "正在下载 ${(progress * 100).toInt()}%" else "正在下载…",
                    fontSize = 12.sp, color = Ink
                )
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x141D1D1A))) {
                    Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(4.dp).background(Green))
                }
                Spacer(Modifier.height(12.dp))
            }
            if (failed) {
                Text("下载没成功，检查网络后再试。", fontSize = 11.5.sp, color = Color(0xFFA6473B))
                Spacer(Modifier.height(10.dp))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                        .background(Color(0x141D1D1A))
                        .clickable(enabled = !downloading) {
                            Update.dismiss(context, info.version)
                            onDismiss()
                        }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("稍后", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Ink)
                }
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(Ink)
                        .clickable(enabled = !downloading) {
                            scope.launch {
                                downloading = true
                                failed = false
                                val file = Update.download(context, info.apkUrl) { done, total ->
                                    if (total > 0) progress = done.toFloat() / total
                                }
                                downloading = false
                                if (file != null) {
                                    Update.install(context, file)
                                    onDismiss()
                                } else {
                                    failed = true
                                }
                            }
                        }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (downloading) "下载中…" else "立即更新",
                        fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF4F5F0)
                    )
                }
            }
        }
    }
}
