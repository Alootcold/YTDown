package com.ytdown.app

import android.app.Application
import android.util.Log
import com.ytdown.app.core.AppContainer
import com.ytdown.app.data.engine.YtDlpManager
import com.ytdown.app.download.DownloadWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 应用入口。
 *
 * 这里只做三件事：建容器、注册通知渠道、恢复任务与把**真实**引擎版本写回设置。
 *
 * ⚠️ **引擎版本检查不在这里做**：检查要联网、可能好几秒，
 *   在后台悄悄做的话用户完全感知不到（看着就像「App 启动后什么都没发生」）。
 *   ⇒ 改由界面层在首次进入时触发，并全程展示「正在检查引擎版本…」。
 */
class YtDownApplication : Application() {

    lateinit var container: AppContainer
        private set

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        DownloadWorker.createNotificationChannel(this)
        // 解析引擎在后台初始化（要解压 Python 运行时，耗时可观）。
        // 解析动作发生前会先 awaitReady()，因此这里不会阻塞任何界面。
        YtDlpManager.init(this)
        applicationScope.launch {
            container.downloadRepository.restore()
            container.historyStore.load()
        }
        // 引擎就绪后把**真实**版本（脚本自带的 __version__）写回设置，供设置页展示
        applicationScope.launch {
            try {
                YtDlpManager.awaitReady()
                container.engineManager.refreshInstalledVersion()
            } catch (error: Exception) {
                Log.w(TAG, "解析引擎未就绪：${error.message}")
            }
        }
    }

    companion object {
        private const val TAG = "YTDown"
    }
}
