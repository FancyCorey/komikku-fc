package tachiyomi.data

import org.junit.platform.launcher.LauncherSession
import org.junit.platform.launcher.LauncherSessionListener

class SqliteTestLauncherListener : LauncherSessionListener {
    override fun launcherSessionOpened(session: LauncherSession) {
        initializeTestSqliteDriver()
    }
}
