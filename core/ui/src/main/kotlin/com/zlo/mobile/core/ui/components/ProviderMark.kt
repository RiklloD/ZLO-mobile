package com.zlo.mobile.core.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zlo.mobile.core.ui.R
import com.zlo.mobile.core.ui.theme.ZloTheme

// Desktop provider artwork. Trademarks belong to their respective owners.
@Composable
fun ProviderMark(providerId: String, modifier: Modifier = Modifier, size: Dp = 20.dp) {
    val key = providerId.trim().lowercase().replace('-', '_').removeSuffix("_cli")
    val family = when {
        key.startsWith("claude") -> "claude"
        key.startsWith("codex") || key.startsWith("openai") || key.startsWith("gpt") -> "openai"
        key.startsWith("antigravity") -> "antigravity"
        key.startsWith("muse") -> "muse"
        key.startsWith("gemini") -> "gemini"
        else -> key
    }
    val ink = ZloTheme.colors.textPrimary
    val (id, tint) = when (family) {
        "antigravity" -> R.drawable.provider_antigravity to Color.Unspecified
        "arcee" -> R.drawable.provider_arcee to ink
        "aws", "aws_bedrock", "bedrock" -> R.drawable.provider_aws to Color(0xFFFF9900)
        "cerebras" -> R.drawable.provider_cerebras to Color(0xFFF15A29)
        "anthropic", "claude" -> R.drawable.provider_claude to Color(0xFFD97757)
        "cloudflare" -> R.drawable.provider_cloudflare to Color(0xFFF38020)
        "cursor" -> R.drawable.provider_cursor to ink
        "deepinfra" -> R.drawable.provider_deepinfra to ink
        "deepseek" -> R.drawable.provider_deepseek to Color(0xFF4D6BFE)
        "fireworks" -> R.drawable.provider_fireworks to Color(0xFF8B5CF6)
        "gemini", "gemini_oauth", "google" -> R.drawable.provider_gemini to Color(0xFF3186FF)
        "copilot", "github_copilot", "githubcopilot" -> R.drawable.provider_githubcopilot to ink
        "grok" -> R.drawable.provider_grok to ink
        "groq" -> R.drawable.provider_groq to Color(0xFFF55036)
        "huggingface" -> R.drawable.provider_huggingface to Color(0xFFFFD21E)
        "inception" -> R.drawable.provider_inception to ink
        "kilocode" -> R.drawable.provider_kilocode to ink
        "kimi", "moonshot" -> R.drawable.provider_kimi to ink
        "lmstudio" -> R.drawable.provider_lmstudio to ink
        "meta" -> R.drawable.provider_meta to Color(0xFF0081FB)
        "minimax" -> R.drawable.provider_minimax to Color(0xFFF23F5D)
        "mistral" -> R.drawable.provider_mistral to Color(0xFFFA520F)
        "muse" -> R.drawable.provider_muse to Color(0xFF0081FB)
        "nebius" -> R.drawable.provider_nebius to ink
        "novita" -> R.drawable.provider_novita to ink
        "nvidia" -> R.drawable.provider_nvidia to Color(0xFF76B900)
        "ollama", "ollama_cloud" -> R.drawable.provider_ollama to ink
        "chatgpt", "openai" -> R.drawable.provider_openai to ink
        "opencode", "opencode_zen" -> R.drawable.provider_opencode to ink
        "openrouter" -> R.drawable.provider_openrouter to ink
        "pi" -> R.drawable.provider_pi to ink
        "dashscope", "qwen" -> R.drawable.provider_qwen to Color(0xFF615CED)
        "sambanova" -> R.drawable.provider_sambanova to Color(0xFFEE7624)
        "stepfun" -> R.drawable.provider_stepfun to ink
        "t3_code", "t3code" -> R.drawable.provider_t3code to Color.Unspecified
        "together" -> R.drawable.provider_together to ink
        "upstage" -> R.drawable.provider_upstage to Color(0xFF805CFB)
        "venice" -> R.drawable.provider_venice to ink
        "vercel", "vercel_ai_gateway" -> R.drawable.provider_vercel to ink
        "xai" -> R.drawable.provider_xai to ink
        "yandex" -> R.drawable.provider_yandex to Color(0xFFFC3F1D)
        "glm", "zai", "zhipu" -> R.drawable.provider_zai to ink
        else -> {
            Box(modifier.size(size), contentAlignment = Alignment.Center) {
                Text(key.take(1).uppercase().ifEmpty { "?" }, color = ZloTheme.colors.textSecondary,
                    fontSize = (size.value * .68f).sp, lineHeight = size.value.sp)
            }
            return
        }
    }
    Icon(painterResource(id), null, modifier.size(size), tint = tint)
}
