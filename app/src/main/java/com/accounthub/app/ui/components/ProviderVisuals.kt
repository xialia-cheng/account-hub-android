package com.accounthub.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.MailOutline
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.accounthub.app.R
import com.accounthub.app.domain.model.Category
import com.accounthub.app.ui.theme.LocalHubDensity

sealed interface BrandAsset {
    data class Png(val filename: String, val hasDarkVariant: Boolean = false) : BrandAsset
    data class Vector(@param:DrawableRes val resId: Int, val drawableName: String) : BrandAsset
}

private val brandIconCache = object : LruCache<String, ImageBitmap>(8 * 1024) {
    override fun sizeOf(key: String, value: ImageBitmap): Int =
        ((value.width.toLong() * value.height.toLong() * 4L) / 1024L).toInt().coerceAtLeast(1)
}

internal fun brandAssetFor(presetId: String): BrandAsset = when (presetId) {
    // Email
    "gmail" -> BrandAsset.Vector(R.drawable.ic_brand_gmail, "ic_brand_gmail")
    "outlook" -> BrandAsset.Png("microsoft-color.png")
    "qq" -> BrandAsset.Vector(R.drawable.ic_brand_qq, "ic_brand_qq")
    "netease-163", "netease-126", "netease-enterprise" -> BrandAsset.Vector(R.drawable.ic_brand_netease, "ic_brand_netease")
    "aliyun-mail" -> BrandAsset.Png("alibabacloud-color.png")
    "tencent-mail" -> BrandAsset.Png("tencentcloud-color.png")
    "189-mail" -> BrandAsset.Vector(R.drawable.ic_brand_chinatelecom, "ic_brand_chinatelecom")
    "sina-mail" -> BrandAsset.Vector(R.drawable.ic_brand_sina, "ic_brand_sina")
    "icloud" -> BrandAsset.Vector(R.drawable.ic_brand_icloud, "ic_brand_icloud")
    "yahoo" -> BrandAsset.Vector(R.drawable.ic_brand_yahoo, "ic_brand_yahoo")
    "proton" -> BrandAsset.Vector(R.drawable.ic_brand_proton, "ic_brand_proton")

    // AI Coding IDE & Agent
    "antigravity" -> BrandAsset.Png("antigravity-color.png")
    "chatgpt-codex" -> BrandAsset.Png("openai.png", hasDarkVariant = true)
    "claude-code" -> BrandAsset.Png("claudecode-color.png")
    "workbuddy" -> BrandAsset.Png("workbuddy-color.png")
    "codebuddy" -> BrandAsset.Png("codebuddy-color.png")
    "opencode" -> BrandAsset.Png("opencode.png", hasDarkVariant = true)
    "trae" -> BrandAsset.Png("trae-color.png")
    "qoder" -> BrandAsset.Png("qoder-color.png")
    "zcode" -> BrandAsset.Png("zai.png", hasDarkVariant = true)
    "kiro" -> BrandAsset.Png("kiro-color.png")
    "cursor" -> BrandAsset.Png("cursor.png", hasDarkVariant = true)
    "windsurf" -> BrandAsset.Png("windsurf.png", hasDarkVariant = true)
    "zed" -> BrandAsset.Vector(R.drawable.ic_brand_zed, "ic_brand_zed")
    "copilot" -> BrandAsset.Png("githubcopilot.png", hasDarkVariant = true)
    "lingma" -> BrandAsset.Png("alibabacloud-color.png")
    "marscode" -> BrandAsset.Png("bytedance-color.png")
    "codegeex" -> BrandAsset.Png("codegeex-color.png")
    "comate" -> BrandAsset.Png("wenxin-color.png")
    "qwen-office" -> BrandAsset.Png("qwen-color.png")
    "doubao-work" -> BrandAsset.Png("doubao-color.png")

    // API & MaaS
    "deepseek" -> BrandAsset.Png("deepseek-color.png")
    "openai" -> BrandAsset.Png("openai.png", hasDarkVariant = true)
    "anthropic" -> BrandAsset.Png("claude-color.png")
    "gemini" -> BrandAsset.Png("gemini-color.png")
    "tokenhub" -> BrandAsset.Vector(R.drawable.ic_brand_chinatelecom, "ic_brand_chinatelecom")
    "dashscope" -> BrandAsset.Png("bailian-color.png")
    "ark" -> BrandAsset.Png("volcengine-color.png")
    "hunyuan" -> BrandAsset.Png("hunyuan-color.png")
    "qianfan" -> BrandAsset.Png("baiducloud-color.png")
    "modelarts" -> BrandAsset.Png("huaweicloud-color.png")
    "jiutian" -> BrandAsset.Vector(R.drawable.ic_brand_chinamobile, "ic_brand_chinamobile")
    "yuanjing" -> BrandAsset.Vector(R.drawable.ic_brand_chinaunicom, "ic_brand_chinaunicom")
    "kimi", "kimi-code" -> BrandAsset.Png("kimi-color.png")
    "zhipu" -> BrandAsset.Png("zhipu-color.png")
    "minimax" -> BrandAsset.Png("minimax-color.png")
    "stepfun" -> BrandAsset.Png("stepfun-color.png")
    "yi" -> BrandAsset.Png("yi-color.png")
    "baichuan" -> BrandAsset.Png("baichuan-color.png")
    "spark" -> BrandAsset.Png("spark-color.png")
    "openrouter" -> BrandAsset.Png("openrouter-color.png")
    "modelscope" -> BrandAsset.Png("modelscope-color.png")
    "groq" -> BrandAsset.Png("groq.png", hasDarkVariant = true)
    "together" -> BrandAsset.Png("together-color.png")
    "fireworks" -> BrandAsset.Png("fireworks-color.png")
    "nanogpt" -> BrandAsset.Vector(R.drawable.ic_brand_nanogpt, "ic_brand_nanogpt")
    "siliconflow" -> BrandAsset.Png("siliconcloud-color.png")

    // AI Chat & Multimodal
    "teleagent" -> BrandAsset.Vector(R.drawable.ic_brand_chinatelecom, "ic_brand_chinatelecom")
    "doubao" -> BrandAsset.Png("doubao-color.png")
    "jimeng" -> BrandAsset.Png("jimeng-color.png")
    "kling" -> BrandAsset.Png("kling-color.png")
    "vidu" -> BrandAsset.Png("vidu-color.png")
    "grok" -> BrandAsset.Png("grok.png", hasDarkVariant = true)
    "perplexity" -> BrandAsset.Png("perplexity-color.png")
    "midjourney" -> BrandAsset.Png("midjourney.png", hasDarkVariant = true)
    "runway" -> BrandAsset.Png("runway.png", hasDarkVariant = true)
    "suno" -> BrandAsset.Png("suno.png", hasDarkVariant = true)

    // Proxy & Custom
    "oneapi" -> BrandAsset.Png("oneapi.png")
    "new-api" -> BrandAsset.Png("newapi-color.png")
    "veloera" -> BrandAsset.Vector(R.drawable.ic_brand_veloera, "ic_brand_veloera")
    "litellm" -> BrandAsset.Vector(R.drawable.ic_brand_litellm, "ic_brand_litellm")
    "custom" -> BrandAsset.Vector(R.drawable.ic_brand_custom, "ic_brand_custom")
    else -> BrandAsset.Vector(R.drawable.ic_brand_custom, "ic_brand_custom")
}

private val BadgeShape = RoundedCornerShape(12.dp)

private fun decodeAndCacheAssetBitmap(context: Context, assetPath: String): ImageBitmap? {
    brandIconCache.get(assetPath)?.let { return it }
    val options = BitmapFactory.Options().apply {
        inSampleSize = 4
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val decoded = runCatching {
        context.assets.open(assetPath).use { stream ->
            BitmapFactory.decodeStream(stream, null, options)?.asImageBitmap()?.apply {
                prepareToDraw()
            }
        }
    }.getOrNull() ?: return null
    brandIconCache.put(assetPath, decoded)
    return decoded
}

suspend fun prewarmBrandIcons(
    context: Context,
    presetIds: List<String>,
    isDarkSurface: Boolean,
) {
    val appContext = context.applicationContext
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        presetIds.asSequence()
            .map(::brandAssetFor)
            .filterIsInstance<BrandAsset.Png>()
            .map { asset ->
                if (isDarkSurface && asset.hasDarkVariant) {
                    "brand_icons/dark/${asset.filename}"
                } else {
                    "brand_icons/${asset.filename}"
                }
            }
            .distinct()
            .forEach { path ->
                decodeAndCacheAssetBitmap(appContext, path)
            }
    }
}

@Composable
fun ProviderIconBadge(
    presetId: String,
    @Suppress("UNUSED_PARAMETER") category: Category,
    modifier: Modifier = Modifier,
    size: Dp = LocalHubDensity.current.iconBadgeSize,
) {
    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val containerColor = if (isDarkSurface) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.surfaceContainerLowest
    }
    val asset = remember(presetId) { brandAssetFor(presetId) }

    Box(
        modifier = modifier
            .size(size)
            .hubContainer(
                shape = BadgeShape,
                color = containerColor,
                borderAlpha = 0.28f,
            )
            .padding(size * 0.16f),
        contentAlignment = Alignment.Center,
    ) {
        when (asset) {
            is BrandAsset.Png -> {
                val context = LocalContext.current.applicationContext
                val assetPath = if (isDarkSurface && asset.hasDarkVariant) {
                    "brand_icons/dark/${asset.filename}"
                } else {
                    "brand_icons/${asset.filename}"
                }
                val cached = remember(assetPath) { brandIconCache.get(assetPath) }
                val asyncBitmap = androidx.compose.runtime.produceState<ImageBitmap?>(
                    initialValue = cached,
                    key1 = assetPath,
                ) {
                    if (value == null) {
                        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            decodeAndCacheAssetBitmap(context, assetPath)
                        }
                    }
                }
                val bitmap = cached ?: asyncBitmap.value
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(MaterialTheme.colorScheme.onSurface),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            is BrandAsset.Vector -> {
                Image(
                    painter = painterResource(asset.resId),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(MaterialTheme.colorScheme.onSurface),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

fun categoryIcon(category: Category): ImageVector = when (category) {
    Category.EMAIL -> Icons.Rounded.MailOutline
    Category.AI_CHAT -> Icons.Rounded.ChatBubbleOutline
    Category.AI_CODE -> Icons.Rounded.Code
    Category.API -> Icons.Rounded.Hub
}
