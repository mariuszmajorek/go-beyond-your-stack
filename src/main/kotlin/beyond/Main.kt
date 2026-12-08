package beyond

import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty

fun main() {
    val service = LearningService(PostgresProfileRepository(Db.connect(DbConfig.fromEnv())), SkillGraph.load())
    service.seedDemoProfiles()
    val port = System.getenv("PORT")?.toIntOrNull() ?: 8080
    embeddedServer(Netty, port = port, host = "127.0.0.1") { module(service) }.start(wait = true)
}
