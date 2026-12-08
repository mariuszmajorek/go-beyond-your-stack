package beyond

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import kotlin.time.Duration

/** One request to the LLM: fixed instructions, then the case at hand. */
data class LlmPrompt(val system: String, val user: String, val maxTokens: Long = 2048)

/** Port: sends one prompt to the LLM and returns its raw text reply. Throws when the call fails. */
fun interface LlmAdvisor {
    suspend fun ask(prompt: LlmPrompt): String
}

/** The LLM can't be called at all (no API key, or forced off); thrown by [FailingLlmAdvisor]. */
class LlmUnavailableException(message: String) : RuntimeException(message)

/** The call reached the LLM API, or tried to, and failed. */
class LlmCallException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/** Adapter that fails every call: used when `FAKE_LLM_FAIL=1` or no API key is set, so the app runs without one. */
class FailingLlmAdvisor(val reason: String) : LlmAdvisor {
    override suspend fun ask(prompt: LlmPrompt): String = throw LlmUnavailableException(reason)
}

enum class LlmFailureKind { UNAVAILABLE, TIMEOUT, API_ERROR, MALFORMED_OUTPUT, INVALID_CONTENT }

/** Why an LLM call gave no usable answer. [reason] is shown to the person in the fallback notice. */
data class LlmFailure(val kind: LlmFailureKind, val reason: String)

sealed interface LlmResult<out T> {
    data class Answer<T>(val value: T) : LlmResult<T>
    data class Failed(val failure: LlmFailure) : LlmResult<Nothing>
}

/**
 * The guard every LLM call goes through: a timeout per call, JSON checked against a fixed shape, and a
 * content check by the caller. Any failure comes back as [LlmResult.Failed] for the caller's fallback;
 * nothing is thrown.
 */
class GuardedLlm(private val advisor: LlmAdvisor, private val timeout: Duration) {
    private val log = LoggerFactory.getLogger(GuardedLlm::class.java)

    /** [check] returns the problems with a well-formed answer (unknown skill IDs, levels out of range); empty means usable. */
    suspend fun <T> askJson(prompt: LlmPrompt, shape: KSerializer<T>, check: (T) -> List<String>): LlmResult<T> {
        val result = attempt(prompt, shape, check)
        if (result is LlmResult.Failed) log.warn("LLM call failed ({}): {}", result.failure.kind, result.failure.reason)
        return result
    }

    private suspend fun <T> attempt(prompt: LlmPrompt, shape: KSerializer<T>, check: (T) -> List<String>): LlmResult<T> {
        val reply = try {
            withTimeoutOrNull(timeout) { advisor.ask(prompt) }
                ?: return failed(LlmFailureKind.TIMEOUT, "Claude did not answer within ${timeout.inWholeSeconds} s")
        } catch (e: CancellationException) {
            throw e
        } catch (e: LlmUnavailableException) {
            return failed(LlmFailureKind.UNAVAILABLE, e.message.orEmpty())
        } catch (e: LlmCallException) {
            return failed(LlmFailureKind.API_ERROR, e.message.orEmpty())
        } catch (e: Exception) {
            // An unexpected exception's message isn't ours to show; the log has the kind.
            log.warn("Unexpected exception from the LLM adapter: {}", e.javaClass.name)
            return failed(LlmFailureKind.API_ERROR, "the call to Claude failed unexpectedly")
        }
        val value = try {
            strictJson.decodeFromString(shape, reply.withoutCodeFence())
        } catch (e: IllegalArgumentException) { // SerializationException included
            return failed(LlmFailureKind.MALFORMED_OUTPUT, "Claude's answer was not in the expected JSON shape")
        }
        val problems = check(value)
        if (problems.isNotEmpty()) return failed(LlmFailureKind.INVALID_CONTENT, "Claude's answer was rejected: ${problems.joinToString("; ")}")
        return LlmResult.Answer(value)
    }

    private fun failed(kind: LlmFailureKind, reason: String) = LlmResult.Failed(LlmFailure(kind, reason))

    private companion object {
        val strictJson = Json { ignoreUnknownKeys = false; isLenient = false }
        val fence = Regex("^```(?:json)?\\s*(.*?)\\s*```$", RegexOption.DOT_MATCHES_ALL)

        /** Models sometimes wrap JSON in a Markdown code fence despite being told not to; that alone isn't malformed. */
        fun String.withoutCodeFence(): String = trim().let { fence.matchEntire(it)?.groupValues?.get(1) ?: it }
    }
}

/** One level an LLM proposed for one skill, as a target level or as a person's level. */
data class SkillLevel(val skillId: Int, val level: Int)

/** Problems with skill levels an LLM proposed: IDs absent from the skill graph, levels outside [levels], repeats. */
fun SkillGraph.problemsWith(proposed: List<SkillLevel>, levels: IntRange): List<String> = buildList {
    val unknown = proposed.map { it.skillId }.filterNot { it in this@problemsWith }
    if (unknown.isNotEmpty()) add("skill IDs absent from the skill graph: ${unknown.joinToString()}")
    val badLevels = proposed.filterNot { it.level in levels }
    if (badLevels.isNotEmpty()) {
        add("levels outside ${levels.first}–${levels.last}: ${badLevels.joinToString { "${it.level} for skill ${it.skillId}" }}")
    }
    val repeated = proposed.groupingBy { it.skillId }.eachCount().filterValues { it > 1 }.keys
    if (repeated.isNotEmpty()) add("skills listed more than once: ${repeated.joinToString()}")
}
