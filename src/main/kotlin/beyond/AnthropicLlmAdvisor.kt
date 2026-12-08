package beyond

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.OutputConfig
import com.anthropic.models.messages.StopReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

val DEFAULT_LLM_TIMEOUT = 20.seconds

/** LLM settings from the environment. The API key is not part of it: it goes straight from the environment to the SDK client. */
data class LlmConfig(val model: String, val timeout: Duration, val forceFail: Boolean) {
    companion object {
        fun fromEnv(env: Map<String, String> = System.getenv()) = LlmConfig(
            model = env["LLM_MODEL"]?.takeIf { it.isNotBlank() } ?: "claude-haiku-5-5",
            timeout = env["LLM_TIMEOUT_SECONDS"]?.toLongOrNull()?.seconds ?: DEFAULT_LLM_TIMEOUT,
            forceFail = env["FAKE_LLM_FAIL"] == "1",
        )
    }
}

/** Picks the adapter: Claude when an API key is set, otherwise (or with `FAKE_LLM_FAIL=1`) one that always fails. */
fun LlmConfig.advisor(apiKey: String? = System.getenv("ANTHROPIC_API_KEY")): LlmAdvisor {
    if (forceFail) return FailingLlmAdvisor("FAKE_LLM_FAIL=1 makes every call to Claude fail")
    if (apiKey.isNullOrBlank()) return FailingLlmAdvisor("No ANTHROPIC_API_KEY is set, so Claude can't be called")
    val client = AnthropicOkHttpClient.builder().apiKey(apiKey).timeout(timeout.toJavaDuration()).build()
    return AnthropicLlmAdvisor(client, model)
}

/** Adapter for the LlmAdvisor port on the official Anthropic Java SDK. */
class AnthropicLlmAdvisor(private val client: AnthropicClient, private val model: String) : LlmAdvisor {
    override suspend fun ask(prompt: LlmPrompt): String = runInterruptible(Dispatchers.IO) {
        val params = MessageCreateParams.builder()
            .model(model)
            .maxTokens(prompt.maxTokens)
            .system(prompt.system)
            .addUserMessage(prompt.user)
            // These are short, well-specified mapping tasks; low effort keeps page loads fast.
            .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.LOW).build())
            .build()
        val message = try {
            client.messages().create(params)
        } catch (e: AnthropicServiceException) {
            throw LlmCallException("Claude API returned ${e.statusCode()}", e)
        } catch (e: AnthropicIoException) {
            throw LlmCallException("Claude API could not be reached", e)
        }
        val stop = message.stopReason().orElse(null)
        if (stop == StopReason.REFUSAL) throw LlmCallException("Claude declined the request")
        if (stop == StopReason.MAX_TOKENS) throw LlmCallException("Claude's answer was cut off")
        message.content().flatMap { it.text().stream().toList() }.joinToString("") { it.text() }
    }
}
