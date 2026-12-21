package com.trydent.pantry.core.ai

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.messages.Base64ImageSource
import com.anthropic.models.messages.ContentBlockParam
import com.anthropic.models.messages.ImageBlockParam
import com.anthropic.models.messages.JsonOutputFormat
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.OutputConfig
import com.anthropic.models.messages.StopReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.time.Duration

/** Anthropic Claude via the official Anthropic Java SDK (structured outputs, effort low, no thinking). */
class ClaudeClient(private val apiKey: String, private val model: String = DEFAULT_MODEL) : AiClient {
    private val client: AnthropicClient by lazy {
        AnthropicOkHttpClient.builder().apiKey(apiKey).timeout(Duration.ofSeconds(120)).build()
    }

    override suspend fun complete(req: AiRequest): AiResult = withContext(Dispatchers.IO) {
        try {
            val blocks = ArrayList<ContentBlockParam>()
            req.images.forEach { img ->
                blocks.add(
                    ContentBlockParam.ofImage(
                        ImageBlockParam.builder().source(
                            Base64ImageSource.builder()
                                .data(java.util.Base64.getEncoder().encodeToString(img))
                                .mediaType(Base64ImageSource.MediaType.IMAGE_JPEG)
                                .build(),
                        ).build(),
                    ),
                )
            }
            blocks.add(ContentBlockParam.ofText(req.user))
            val params = MessageCreateParams.builder()
                .model(model)
                .maxTokens(req.maxTokens.toLong())
                .system(req.system)
                .outputConfig(
                    OutputConfig.builder()
                        .effort(OutputConfig.Effort.LOW)
                        .format(JsonOutputFormat.builder().schema(schemaOf(req.schema)).build())
                        .build(),
                )
                .addUserMessageOfContentBlockParams(blocks)
                .build()
            val msg = client.messages().create(params)
            val stop = msg.stopReason().orElse(null)
            if (stop == StopReason.REFUSAL) return@withContext AiResult.Refused("Claude declined to answer this request.")
            val text = msg.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("")
            if (stop == StopReason.MAX_TOKENS && JsonExtract.firstJson(text) == null) {
                return@withContext AiResult.BadResponse("The reply was cut off (token limit).")
            }
            badJson(text)
        } catch (e: UnauthorizedException) { AiResult.Auth(e.message ?: "Invalid API key")
        } catch (e: PermissionDeniedException) { AiResult.Auth(e.message ?: "Access denied")
        } catch (e: RateLimitException) { AiResult.RateLimited(e.message ?: "Rate limited")
        } catch (e: AnthropicIoException) { ioFailure(e.cause ?: e)
        } catch (e: AnthropicServiceException) {
            val code = e.statusCode()
            if (code == 404) AiResult.ModelUnavailable(e.message ?: "Model not found")
            else if (code >= 500 || code == 408 || code == 529) AiResult.Busy("Server error ($code)") else AiResult.BadResponse("HTTP $code: ${e.message}")
        } catch (e: com.anthropic.errors.AnthropicException) { AiResult.BadResponse(e.message ?: "Unexpected reply from Anthropic.")
        }
    }

    override suspend fun listModels(): List<AiModel> = withContext(Dispatchers.IO) {
        try {
            client.models().list().autoPager().stream().toList().map { AiModel(it.id(), it.displayName()) }
        } catch (e: UnauthorizedException) { throw AiException(AiResult.Auth(e.message ?: "Invalid API key"))
        } catch (e: PermissionDeniedException) { throw AiException(AiResult.Auth(e.message ?: "Access denied"))
        } catch (e: AnthropicIoException) { throw AiException(ioFailure(e.cause ?: e))
        } catch (e: com.anthropic.errors.AnthropicException) { throw AiException(AiResult.BadResponse(e.message ?: "Unexpected reply from Anthropic."))
        }
    }

    companion object {
        const val DEFAULT_MODEL = "claude-haiku-5-5"

        /** JSON Schema object -> the SDK's schema holder (each top-level keyword becomes a property). */
        fun schemaOf(schema: JsonObject): JsonOutputFormat.Schema {
            val b = JsonOutputFormat.Schema.builder()
            for ((k, v) in schema) b.putAdditionalProperty(k, JsonValue.from(SchemaUtil.toJava(v)))
            return b.build()
        }
    }
}
