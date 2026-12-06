package com.accounthub.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.MailOutline
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.accounthub.app.domain.model.Category
import com.accounthub.app.ui.theme.LocalHubDensity
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private enum class BrandMark {
    GMAIL,
    OUTLOOK,
    ANTIGRAVITY,
    GEMINI,
    OPENAI,
    CLAUDE,
    DEEPSEEK,
    CURSOR,
    PROTON,
    MONOGRAM,
}

data class ProviderBrand(
    val monogram: String,
    val containerColor: Color,
    val contentColor: Color,
    val icon: ImageVector? = null,
)

private fun brandMarkFor(presetId: String): BrandMark = when (presetId) {
    "gmail" -> BrandMark.GMAIL
    "outlook" -> BrandMark.OUTLOOK
    "antigravity" -> BrandMark.ANTIGRAVITY
    "gemini" -> BrandMark.GEMINI
    "chatgpt-codex", "openai" -> BrandMark.OPENAI
    "claude-code", "anthropic" -> BrandMark.CLAUDE
    "deepseek" -> BrandMark.DEEPSEEK
    "cursor" -> BrandMark.CURSOR
    "proton" -> BrandMark.PROTON
    else -> BrandMark.MONOGRAM
}

fun providerBrand(presetId: String, category: Category): ProviderBrand = when (presetId) {
    "gmail" -> ProviderBrand("M", Color(0xFFFFFFFF), Color(0xFFEA4335))
    "outlook" -> ProviderBrand("O", Color(0xFF0078D4), Color.White)
    "qq" -> ProviderBrand("QQ", Color(0xFF12B7F5), Color.White)
    "netease-163", "netease-126", "netease-enterprise" -> ProviderBrand("网", Color(0xFFD43C33), Color.White)
    "aliyun-mail" -> ProviderBrand("阿", Color(0xFFFF6A00), Color.White)
    "tencent-mail" -> ProviderBrand("企", Color(0xFF0052D9), Color.White)
    "189-mail" -> ProviderBrand("189", Color(0xFF0066CC), Color.White)
    "sina-mail" -> ProviderBrand("浪", Color(0xFFE6162D), Color.White)
    "icloud" -> ProviderBrand("iC", Color(0xFF3478F6), Color.White, Icons.Rounded.CloudQueue)
    "yahoo" -> ProviderBrand("Y!", Color(0xFF6001D2), Color.White)
    "proton" -> ProviderBrand("P", Color(0xFF6D4AFF), Color.White)
    "antigravity" -> ProviderBrand("AG", Color(0xFF1A73E8), Color.White)
    "gemini" -> ProviderBrand("Ge", Color(0xFF1A73E8), Color.White)
    "chatgpt-codex", "openai" -> ProviderBrand("OA", Color(0xFF10A37F), Color.White)
    "claude-code", "anthropic" -> ProviderBrand("C", Color(0xFFD97757), Color.White)
    "deepseek" -> ProviderBrand("DS", Color(0xFF4D6BFE), Color.White)
    "workbuddy" -> ProviderBrand("WB", Color(0xFF0052D9), Color.White)
    "codebuddy" -> ProviderBrand("CB", Color(0xFF00A870), Color.White)
    "opencode" -> ProviderBrand("OC", Color(0xFF18181B), Color.White, Icons.Rounded.Terminal)
    "trae" -> ProviderBrand("TR", Color(0xFF00C27C), Color.White)
    "qoder" -> ProviderBrand("QD", Color(0xFFFF6A00), Color.White)
    "zcode", "zhipu" -> ProviderBrand("智", Color(0xFF3355FF), Color.White)
    "kiro" -> ProviderBrand("KR", Color(0xFF7C3AED), Color.White)
    "cursor" -> ProviderBrand("Cu", Color(0xFF111827), Color.White)
    "windsurf" -> ProviderBrand("WS", Color(0xFF09B6A2), Color.White)
    "zed" -> ProviderBrand("Z", Color(0xFF084CCF), Color.White)
    "copilot" -> ProviderBrand("CP", Color(0xFF24292F), Color.White)
    "nanogpt" -> ProviderBrand("NG", Color(0xFF2563EB), Color.White)
    "siliconflow" -> ProviderBrand("SF", Color(0xFF6366F1), Color.White)
    "openrouter" -> ProviderBrand("OR", Color(0xFF4F46E5), Color.White)
    "tokenhub", "teleagent" -> ProviderBrand("星", Color(0xFF005BAC), Color.White)
    "dashscope", "lingma", "qwen-office" -> ProviderBrand("通", Color(0xFF624AFF), Color.White)
    "ark", "doubao", "doubao-work", "jimeng", "marscode" -> ProviderBrand("豆", Color(0xFF1664FF), Color.White)
    "kimi" -> ProviderBrand("K", Color(0xFF1D2129), Color.White)
    "grok" -> ProviderBrand("X", Color(0xFF111111), Color.White)
    "perplexity" -> ProviderBrand("Px", Color(0xFF20808D), Color.White)
    "oneapi", "new-api", "veloera", "litellm", "custom" -> ProviderBrand("API", Color(0xFF0F766E), Color.White, Icons.Rounded.Hub)
    else -> when (category) {
        Category.EMAIL -> ProviderBrand("邮", Color(0xFF2563EB), Color.White, Icons.Rounded.Email)
        Category.AI_CHAT -> ProviderBrand("AI", Color(0xFF7C3AED), Color.White, Icons.Rounded.ChatBubbleOutline)
        Category.AI_CODE -> ProviderBrand("IDE", Color(0xFF059669), Color.White, Icons.Rounded.Code)
        Category.API -> ProviderBrand("API", Color(0xFF0F766E), Color.White, Icons.Rounded.Hub)
    }
}

@Composable
fun ProviderIconBadge(
    presetId: String,
    category: Category,
    modifier: Modifier = Modifier,
    size: Dp = LocalHubDensity.current.iconBadgeSize,
) {
    val brand = providerBrand(presetId, category)
    val mark = brandMarkFor(presetId)
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(brand.containerColor),
        contentAlignment = Alignment.Center,
    ) {
        if (mark != BrandMark.MONOGRAM) {
            VectorBrandGlyph(
                mark = mark,
                tint = brand.contentColor,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(size * 0.18f),
            )
        } else if (brand.icon != null) {
            Icon(
                imageVector = brand.icon,
                contentDescription = null,
                tint = brand.contentColor,
                modifier = Modifier.size(size * 0.56f),
            )
        } else {
            Text(
                text = brand.monogram,
                color = brand.contentColor,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = when {
                        brand.monogram.length >= 3 -> 11.sp
                        brand.monogram.length == 2 -> 13.sp
                        else -> 15.sp
                    },
                ),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun VectorBrandGlyph(
    mark: BrandMark,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = (minOf(w, h) * 0.13f).coerceAtLeast(1.8f)
        when (mark) {
            BrandMark.GMAIL -> {
                // Multi-color M envelope mark
                val left = w * 0.1f
                val right = w * 0.9f
                val top = h * 0.22f
                val bottom = h * 0.82f
                val midX = w * 0.5f
                val midY = h * 0.56f
                drawLine(Color(0xFF4285F4), Offset(left, bottom), Offset(left, top), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(Color(0xFF34A853), Offset(right, bottom), Offset(right, top), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(Color(0xFFEA4335), Offset(left, top), Offset(midX, midY), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(Color(0xFFFBBC05), Offset(midX, midY), Offset(right, top), strokeWidth = stroke, cap = StrokeCap.Round)
            }
            BrandMark.OUTLOOK -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.1f, h * 0.2f),
                    size = Size(w * 0.8f, h * 0.6f),
                    cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
                    style = Stroke(width = stroke),
                )
                drawLine(tint, Offset(w * 0.14f, h * 0.26f), Offset(w * 0.5f, h * 0.54f), strokeWidth = stroke, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.86f, h * 0.26f), Offset(w * 0.5f, h * 0.54f), strokeWidth = stroke, cap = StrokeCap.Round)
            }
            BrandMark.ANTIGRAVITY -> {
                // Ascending apex A + orbital arc
                val apex = Path().apply {
                    moveTo(w * 0.2f, h * 0.82f)
                    lineTo(w * 0.5f, h * 0.16f)
                    lineTo(w * 0.8f, h * 0.82f)
                }
                drawPath(apex, color = tint, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawArc(
                    color = Color(0xFF93C5FD),
                    startAngle = 200f,
                    sweepAngle = 140f,
                    useCenter = false,
                    topLeft = Offset(w * 0.14f, h * 0.48f),
                    size = Size(w * 0.72f, h * 0.28f),
                    style = Stroke(width = stroke * 0.85f, cap = StrokeCap.Round),
                )
            }
            BrandMark.GEMINI -> {
                // Four-point sparkle star
                val cx = w * 0.5f
                val cy = h * 0.5f
                val star = Path().apply {
                    moveTo(cx, h * 0.08f)
                    quadraticTo(cx, cy, w * 0.92f, cy)
                    quadraticTo(cx, cy, cx, h * 0.92f)
                    quadraticTo(cx, cy, w * 0.08f, cy)
                    quadraticTo(cx, cy, cx, h * 0.08f)
                    close()
                }
                drawPath(star, color = tint)
            }
            BrandMark.OPENAI -> {
                // Six-petal hexagonal knot
                val cx = w * 0.5f
                val cy = h * 0.5f
                val r = minOf(w, h) * 0.24f
                for (i in 0 until 6) {
                    val angle = i * PI / 3.0
                    val px = cx + (r * 0.85f * cos(angle)).toFloat()
                    val py = cy + (r * 0.85f * sin(angle)).toFloat()
                    drawCircle(
                        color = tint,
                        radius = r * 0.72f,
                        center = Offset(px, py),
                        style = Stroke(width = stroke * 0.72f),
                    )
                }
            }
            BrandMark.CLAUDE -> {
                // 8-ray starburst mark
                val cx = w * 0.5f
                val cy = h * 0.5f
                val r = minOf(w, h) * 0.42f
                for (i in 0 until 8) {
                    val angle = i * PI / 4.0
                    val end = Offset(cx + (r * cos(angle)).toFloat(), cy + (r * sin(angle)).toFloat())
                    drawLine(tint, Offset(cx, cy), end, strokeWidth = stroke * 0.85f, cap = StrokeCap.Round)
                }
            }
            BrandMark.DEEPSEEK -> {
                // Stylized whale/wave curve
                val wave = Path().apply {
                    moveTo(w * 0.14f, h * 0.62f)
                    cubicTo(w * 0.28f, h * 0.2f, w * 0.7f, h * 0.2f, w * 0.86f, h * 0.56f)
                    cubicTo(w * 0.72f, h * 0.78f, w * 0.34f, h * 0.84f, w * 0.14f, h * 0.62f)
                    close()
                }
                drawPath(wave, color = tint, style = Stroke(width = stroke, join = StrokeJoin.Round))
                drawCircle(color = tint, radius = stroke * 0.6f, center = Offset(w * 0.64f, h * 0.48f))
            }
            BrandMark.CURSOR -> {
                // Isometric cursor arrow
                val pointer = Path().apply {
                    moveTo(w * 0.22f, h * 0.16f)
                    lineTo(w * 0.84f, h * 0.5f)
                    lineTo(w * 0.52f, h * 0.58f)
                    lineTo(w * 0.36f, h * 0.86f)
                    close()
                }
                drawPath(pointer, color = tint)
            }
            BrandMark.PROTON -> {
                // Shielded envelope
                val shield = Path().apply {
                    moveTo(w * 0.18f, h * 0.24f)
                    lineTo(w * 0.5f, h * 0.12f)
                    lineTo(w * 0.82f, h * 0.24f)
                    lineTo(w * 0.82f, h * 0.62f)
                    quadraticTo(w * 0.5f, h * 0.88f, w * 0.18f, h * 0.62f)
                    close()
                }
                drawPath(shield, color = tint, style = Stroke(width = stroke, join = StrokeJoin.Round))
            }
            BrandMark.MONOGRAM -> Unit
        }
    }
}

fun categoryIcon(category: Category): ImageVector = when (category) {
    Category.EMAIL -> Icons.Rounded.MailOutline
    Category.AI_CHAT -> Icons.Rounded.ChatBubbleOutline
    Category.AI_CODE -> Icons.Rounded.Code
    Category.API -> Icons.Rounded.Hub
}
