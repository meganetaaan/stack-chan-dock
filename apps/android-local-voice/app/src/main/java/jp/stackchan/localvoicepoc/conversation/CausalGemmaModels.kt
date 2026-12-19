package jp.stackchan.localvoicepoc.conversation

import android.content.Context
import jp.stackchan.localvoicepoc.model.GemmaModelStore
import jp.stackchan.localvoicepoc.model.LanguageModelRuntime
import jp.stackchan.localvoicepoc.model.LanguageModelSpec

internal class CausalGemmaModels(private val context: Context) {
    private fun store(file: String, bytes: Long, digest: String) = GemmaModelStore(
        context,
        LanguageModelSpec(
            "gemma-4-e2b-causal-b13435", "Gemma 4 E2B (逐次入力)", "E2B",
            "ggml-org/gemma-4-E2B-it-GGUF", "2a8538c2e2d4687953a86c422c7c623cfd022880",
            file, bytes, digest, LanguageModelRuntime.LLAMA_CPP, "llama.cpp b13435",
            "GGUF", 2048, "Apache-2.0", "https://www.apache.org/licenses/LICENSE-2.0",
        ),
    )

    private val model = store("gemma-4-E2B-it-Q4_0.gguf", 2_841_481_184L,
        "8e30dff3ac4c8434c49a7036fa15564bdbb6044e42bf04550bf1a096ad7e6a52")
    private val projector = store("mmproj-gemma-4-E2B-it-Q8_0.gguf", 557_368_096L,
        "042cc2561806cd3b5cb5efb25cab76911e3100c43cc09d854904f921924b1429")

    fun isPrepared() = model.isPrepared() && projector.isPrepared()

    suspend fun prepare(onProgress: suspend (String, GemmaModelStore.Progress) -> Unit):
        PackagedGemmaRunner.CheckedModels {
        val weights = model.prepare { onProgress("モデル 1/2", it) }
        val audio = projector.prepare { onProgress("音声モデル 2/2", it) }
        return PackagedGemmaRunner.CheckedModels(weights, audio)
    }
}
