package beyond

import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty

fun main() {
    val graph = SkillGraph.load()
    val catalog = GoalCatalog.load(graph) // fails fast if a goal names a skill the graph lacks
    val service = LearningService(PostgresProfileRepository(Db.connect(DbConfig.fromEnv())), graph, catalog)
    service.seedDemoProfiles()
    val port = System.getenv("PORT")?.toIntOrNull() ?: 8080
    embeddedServer(Netty, port = port, host = "127.0.0.1") { module(service) }.start(wait = true)
}
