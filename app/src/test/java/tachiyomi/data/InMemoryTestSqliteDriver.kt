package tachiyomi.data

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver

internal fun initializeTestSqliteDriver() {
    // DriverManager may have discovered providers through a different test class loader.
    Class.forName("org.sqlite.JDBC", true, JdbcSqliteDriver::class.java.classLoader)
}

internal fun openInMemoryTestDriver(): JdbcSqliteDriver {
    initializeTestSqliteDriver()
    return JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
}
