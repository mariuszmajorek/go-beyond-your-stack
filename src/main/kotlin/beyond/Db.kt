package beyond

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.flywaydb.core.Flyway
import org.jetbrains.exposed.v1.jdbc.Database

/** Connection settings. Read from the environment; nothing secret is kept in the repo. */
data class DbConfig(val url: String, val user: String, val password: String?) {
    companion object {
        fun fromEnv(env: Map<String, String> = System.getenv()) = DbConfig(
            url = env["DATABASE_URL"] ?: "jdbc:postgresql://localhost:54399/beyond",
            user = env["DATABASE_USER"] ?: "beyond",
            password = env["DATABASE_PASSWORD"],
        )
    }
}

object Db {
    /** Opens a pool, applies Flyway migrations and hands the pool to Exposed. */
    fun connect(config: DbConfig): Database {
        val dataSource = HikariDataSource(HikariConfig().apply {
            jdbcUrl = config.url
            username = config.user
            config.password?.let { password = it }
            maximumPoolSize = 5
        })
        Flyway.configure().dataSource(dataSource).load().migrate()
        return Database.connect(dataSource)
    }
}
