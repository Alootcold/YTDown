package com.ytdown.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ytdown.app.data.model.AppSettings
import com.ytdown.app.ui.navigation.YTDownApp
import com.ytdown.app.ui.theme.YTDownTheme

/**
 * 唯一的 Activity。界面全部由 Compose 绘制，**不使用系统 ActionBar**。
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 全面屏（edge-to-edge）：内容铺满整块屏幕，系统栏透明叠在内容之上。
        // 两行都写是刻意的 —— enableEdgeToEdge() 负责系统栏图标明暗，
        // setDecorFitsSystemWindows(false) 负责窗口本身不预留系统栏空间，
        // 两者都显式声明，避免不同 API 级别上的行为漂移。
        enableEdgeToEdge()
        WindowCompat.setDecorFitsSystemWindows(window, false)

        val container = (application as YtDownApplication).container
        val sharedLink = intent?.takeIf { it.action == Intent.ACTION_SEND }
            ?.getStringExtra(Intent.EXTRA_TEXT)

        setContent {
            val settings by container.settingsStore.settings
                .collectAsStateWithLifecycle(initialValue = AppSettings())
            YTDownTheme(themeMode = settings.themeMode) {
                // 根节点铺满整屏；页面各自处理状态栏 / 导航栏 inset。
                Box(modifier = Modifier.fillMaxSize()) {
                    YTDownApp(container = container, initialSharedLink = sharedLink)
                }
            }
        }
    }
}
