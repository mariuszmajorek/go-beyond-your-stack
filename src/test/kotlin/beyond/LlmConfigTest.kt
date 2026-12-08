package beyond

import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test

/** Which adapter the environment selects: Claude only with an API key and without FAKE_LLM_FAIL=1. */
class LlmConfigTest {
    @Test
    fun `without an API key the fail-always adapter is used`() {
        LlmConfig.fromEnv(emptyMap()).advisor(apiKey = null).shouldBeInstanceOf<FailingLlmAdvisor>()
        LlmConfig.fromEnv(emptyMap()).advisor(apiKey = " ").shouldBeInstanceOf<FailingLlmAdvisor>()
    }

    @Test
    fun `FAKE_LLM_FAIL=1 forces the fail-always adapter even with an API key`() {
        val advisor = LlmConfig.fromEnv(mapOf("FAKE_LLM_FAIL" to "1")).advisor(apiKey = "test-key-not-real")

        advisor.shouldBeInstanceOf<FailingLlmAdvisor>().reason shouldBe "FAKE_LLM_FAIL=1 makes every call to Claude fail"
    }

    @Test
    fun `with an API key Claude is used, with the configured model defaulting to Haiku`() {
        LlmConfig.fromEnv(emptyMap()).advisor(apiKey = "test-key-not-real").shouldBeInstanceOf<AnthropicLlmAdvisor>()
        LlmConfig.fromEnv(emptyMap()).model shouldBe "claude-haiku-5-5"
        LlmConfig.fromEnv(mapOf("LLM_MODEL" to "claude-sonnet-5-5")).model shouldBe "claude-sonnet-5-5"
    }
}
