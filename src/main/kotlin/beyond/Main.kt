package beyond

import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import org.slf4j.LoggerFactory

fun main() {
    val graph = SkillGraph.load()
    val catalog = GoalCatalog.load(graph) // fails fast if a goal names a skill the graph lacks
    val llmConfig = LlmConfig.fromEnv()
    val advisor = llmConfig.advisor()
    val log = LoggerFactory.getLogger("beyond")
    if (advisor is FailingLlmAdvisor) log.warn("Claude is off ({}); every LLM feature uses its fallback", advisor.reason)
    else log.info("Claude is on, model {}", llmConfig.model)
    val llm = GuardedLlm(advisor, llmConfig.timeout)
    val service = LearningService(PostgresProfileRepository(Db.connect(DbConfig.fromEnv())), graph, catalog, llm)
    service.seedDemoProfiles()
    val port = System.getenv("PORT")?.toIntOrNull() ?: 8080
    embeddedServer(Netty, port = port, host = "127.0.0.1") { module(service) }.start(wait = true)
}
