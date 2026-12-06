package app.merona.photo.ai

import android.app.ActivityManager
import android.content.Context
import java.util.Locale

/** How the ONNX graph wants its pixels and how its output is scaled. */
enum class InpaintRuntime {
    /** MI-GAN pipeline: uint8 RGB in and out, arbitrary input size, 255 means hole. */
    MIGAN_PIPELINE,

    /** 512x512 float RGB in 0..1, mask 1 means hole, output 0..255. */
    LAMA_512,

    /** 512x512 float RGB in 0..1, mask 1 means hole, output 0..1. */
    FLOAT_512,
}

/**
 * One downloadable inpainting model.
 *
 * Everything here is checked before inference: the download is pinned to a
 * specific file and hash, and the app never ships the weights itself.
 */
data class InpaintModel(
    val id: String,
    val name: String,
    val summary: String,
    val description: String,
    val downloadUrl: String,
    val sha256: String,
    val downloadBytes: Long,
    val downloadFileName: String,
    val modelFile: String,
    val runtime: InpaintRuntime,
    val outputScale: Float = 1f,
    val outputBias: Float = 0f,
    val minRamGb: Int,
    val peakMemoryMb: Int,
    val speed: String,
    val bestFor: String,
    val license: String,
    val sourceLabel: String,
    val sourceUrl: String,
) {
    val sizeLabel: String get() = formatBytes(downloadBytes)
}

object ModelCatalog {
    const val MIGAN_ID = "migan"
    const val LAMA_ID = "lama"
    const val AOT_ID = "aot"

    val models: List<InpaintModel> = listOf(
        InpaintModel(
            id = MIGAN_ID,
            name = "MI-GAN",
            summary = "Fast, small, good for everyday objects",
            description = "A mobile-first GAN trained on Places2 scenes. It is the least " +
                "demanding model here and the best first choice for phones with 4 GB of RAM. " +
                "Small objects and simple backgrounds fill cleanly. Very large holes can look soft.",
            downloadUrl = "https://huggingface.co/CardAnvilModels/MI-GAN-ONNX/resolve/" +
                "9c2a4615bb12ab02b90f13cd5ea2db14bf5bc9d2/migan_pipeline_v2.onnx",
            sha256 = "6f1f3530a1a2324b19752018ce756088b07973cda8d7d890034ace5c8a48c40b",
            downloadBytes = 28_079_181L,
            downloadFileName = "migan_pipeline_v2.onnx",
            modelFile = "migan_pipeline_v2.onnx",
            runtime = InpaintRuntime.MIGAN_PIPELINE,
            minRamGb = 4,
            peakMemoryMb = 1024,
            speed = "1 to 3 seconds",
            bestFor = "Small objects, streets, landscapes",
            license = "MIT",
            sourceLabel = "Hugging Face: CardAnvilModels/MI-GAN-ONNX",
            sourceUrl = "https://huggingface.co/CardAnvilModels/MI-GAN-ONNX",
        ),
        InpaintModel(
            id = LAMA_ID,
            name = "LaMa",
            summary = "Best fill quality for large areas",
            description = "Large Mask Inpainting from Samsung AI. It handles wide holes and " +
                "complex backgrounds better than the smaller models, but the graph is large. " +
                "The first run takes several seconds while the weights load. Use it on a phone " +
                "with 6 GB of RAM or more.",
            downloadUrl = "https://huggingface.co/Carve/LaMa-ONNX/resolve/" +
                "c3c0c9e468934d62e79c329e35d82dd09ff8c444/lama_fp32.onnx",
            sha256 = "1faef5301d78db7dda502fe59966957ec4b79dd64e16f03ed96913c7a4eb68d6",
            downloadBytes = 208_044_816L,
            downloadFileName = "lama_fp32.onnx",
            modelFile = "lama_fp32.onnx",
            runtime = InpaintRuntime.LAMA_512,
            outputScale = 1f,
            minRamGb = 6,
            peakMemoryMb = 2048,
            speed = "5 to 20 seconds",
            bestFor = "Large objects, busy backgrounds",
            license = "Apache-2.0",
            sourceLabel = "Hugging Face: Carve/LaMa-ONNX",
            sourceUrl = "https://huggingface.co/Carve/LaMa-ONNX",
        ),
        InpaintModel(
            id = AOT_ID,
            name = "AOT-GAN",
            summary = "Portrait and face fills",
            description = "Aggregated Contextual Transformations, exported by Qualcomm for " +
                "on-device use. This checkpoint was trained on CelebAHQ, so it is strongest on " +
                "faces and portraits and weaker on open scenery. Fast on most phones.",
            downloadUrl = "https://huggingface.co/qualcomm/AOT-GAN/resolve/" +
                "39a25b2562a06e975552b6dfd4ed1ea523f23ed2/AOT-GAN.onnx",
            sha256 = "2b169197f5ac2d6eae199822e75b2c27b13937d12876ede9491c6729dd217bba",
            downloadBytes = 60_871_417L,
            downloadFileName = "AOT-GAN.onnx",
            modelFile = "AOT-GAN.onnx",
            runtime = InpaintRuntime.FLOAT_512,
            outputScale = 127.5f,
            outputBias = 127.5f,
            minRamGb = 4,
            peakMemoryMb = 700,
            speed = "1 to 4 seconds",
            bestFor = "Faces, skin, portraits",
            license = "MIT",
            sourceLabel = "Hugging Face: qualcomm/AOT-GAN",
            sourceUrl = "https://huggingface.co/qualcomm/AOT-GAN",
        ),
    )

    fun byId(id: String?): InpaintModel? = models.firstOrNull { it.id == id }
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1000) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB")
    var value = bytes.toDouble() / 1000.0
    var unit = 0
    while (value >= 1000.0 && unit < units.lastIndex) {
        value /= 1000.0
        unit++
    }
    return String.format(Locale.US, if (value >= 100) "%.0f %s" else "%.1f %s", value, units[unit])
}

/** Total and available RAM, used for the compatibility line in Settings. */
data class DeviceMemory(val totalBytes: Long, val availableBytes: Long) {
    val totalGb: Float get() = totalBytes / (1024f * 1024f * 1024f)

    fun label(): String {
        val total = String.format(Locale.US, "%.1f GB", totalGb)
        val free = formatBytes(availableBytes)
        return "$total total, $free free"
    }

    fun warningFor(model: InpaintModel): String? =
        if (totalGb + 0.15f < model.minRamGb) {
            "This phone may run out of memory with ${model.name}. It asks for about " +
                "${model.minRamGb} GB of RAM."
        } else {
            null
        }
}

object DeviceMemoryReader {
    fun read(context: Context): DeviceMemory {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        return DeviceMemory(
            totalBytes = if (info.totalMem > 0) info.totalMem else 4L * 1024 * 1024 * 1024,
            availableBytes = info.availMem.coerceAtLeast(0L),
        )
    }
}
