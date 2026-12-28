package ai.antigem.ui.components

import ai.antigem.R
import ai.antigem.domain.model.AgentKind
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource

/** Android painter supplier for shared [AgentLogo] in [AgentBrand.kt] using original Openagent vector icons. */
internal val AndroidAgentLogoPainter = AgentLogoPainter { agent, _ ->
    val logo = when (agent) {
        AgentKind.AGY -> R.drawable.agent_logo_opengravity
        AgentKind.CLAUDE -> R.drawable.agent_logo_opencode
        AgentKind.OPENCODE -> R.drawable.agent_logo_openforge
        AgentKind.CODEX -> R.drawable.agent_logo_openx
        AgentKind.DSH -> R.drawable.agent_logo_openseek
        AgentKind.LOCAL -> null
    }
    logo?.let { painterResource(it) }
}
