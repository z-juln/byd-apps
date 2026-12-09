package com.byd.virtualcontainer.runtime

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.graphics.Color
import androidx.window.embedding.DividerAttributes
import androidx.window.embedding.RuleController
import androidx.window.embedding.SplitAttributes
import androidx.window.embedding.SplitController
import androidx.window.embedding.SplitInfo
import androidx.window.embedding.SplitPairFilter
import androidx.window.embedding.SplitPairRule
import androidx.window.embedding.SplitRule
import com.byd.virtualcontainer.model.SplitSide
import com.byd.virtualcontainer.model.WorkspaceRatio
import com.byd.virtualcontainer.ui.MainActivity
import kotlinx.coroutines.flow.Flow

data class WorkspaceSplitConfig(
    val primaryAppRatio: WorkspaceRatio = WorkspaceRatio.ONE_THIRD,
    val primaryAppSide: SplitSide = SplitSide.LEFT,
    val twoAppsActive: Boolean = false,
)

class SplitEmbeddingManager(private val context: Context) {
    private val splitController: SplitController by lazy { SplitController.getInstance(context) }
    private val ruleController: RuleController by lazy { RuleController.getInstance(context) }

    @Volatile
    private var currentConfig: WorkspaceSplitConfig = WorkspaceSplitConfig()

    @Volatile
    private var activeSplits: List<SplitInfo> = emptyList()
    private var rulesInstalled = false

    fun isSupported(): Boolean {
        return runCatching {
            splitController.splitSupportStatus == SplitController.SplitSupportStatus.SPLIT_AVAILABLE
        }.getOrDefault(false)
    }

    fun splitInfoFlow(activity: Activity): Flow<List<SplitInfo>> {
        return splitController.splitInfoList(activity)
    }

    fun onActiveSplitsChanged(splits: List<SplitInfo>) {
        activeSplits = splits
    }

    fun installRulesIfNeeded() {
        if (rulesInstalled || !isSupported()) {
            return
        }
        runCatching {
            ruleController.clearRules()
            val filters = buildPairFilters()
            val pairRule = SplitPairRule.Builder(filters)
                .setDefaultSplitAttributes(buildSplitAttributes(currentConfig))
                .setMinWidthDp(0)
                .setMinSmallestWidthDp(0)
                .setFinishPrimaryWithSecondary(SplitRule.FinishBehavior.NEVER)
                .setFinishSecondaryWithPrimary(SplitRule.FinishBehavior.NEVER)
                .setClearTop(false)
                .build()

            ruleController.addRule(pairRule)
            splitController.setSplitAttributesCalculator { _ ->
                buildSplitAttributes(currentConfig)
            }
            rulesInstalled = true
        }
    }

    fun applyConfig(config: WorkspaceSplitConfig) {
        currentConfig = config
        if (!isSupported()) {
            return
        }
        installRulesIfNeeded()
        val targetAttrs = buildSplitAttributes(config)
        activeSplits.forEach { splitInfo ->
            runCatching {
                splitController.updateSplitAttributes(splitInfo, targetAttrs)
            }
        }
    }

    private fun buildPairFilters(): Set<SplitPairFilter> {
        val pkg = context.packageName
        val mainComponent = ComponentName(pkg, MainActivity::class.java.name)
        val proxySlots = (0 until 10).flatMap { index ->
            listOf(
                ComponentName(pkg, "top.niunaijun.blackbox.proxy.ProxyActivity\$P$index"),
                ComponentName(pkg, "top.niunaijun.blackbox.proxy.TransparentProxyActivity\$P$index"),
            )
        }
        val filters = LinkedHashSet<SplitPairFilter>()
        for (slot in proxySlots) {
            filters.add(SplitPairFilter(mainComponent, slot, null))
        }
        for (primary in proxySlots) {
            for (secondary in proxySlots) {
                filters.add(SplitPairFilter(primary, secondary, null))
            }
        }
        return filters
    }

    internal fun buildSplitAttributes(config: WorkspaceSplitConfig): SplitAttributes {
        if (config.primaryAppRatio.isFullScreen) {
            return SplitAttributes.Builder()
                .setSplitType(SplitAttributes.SplitType.SPLIT_TYPE_EXPAND)
                .build()
        }

        val appFraction = config.primaryAppRatio.fraction
        val primaryContainerRatio: Float
        val direction: SplitAttributes.LayoutDirection

        if (config.twoAppsActive) {
            // Primary container = first guest app; Secondary container = second guest app
            primaryContainerRatio = appFraction
            direction = if (config.primaryAppSide == SplitSide.LEFT) {
                SplitAttributes.LayoutDirection.LEFT_TO_RIGHT
            } else {
                SplitAttributes.LayoutDirection.RIGHT_TO_LEFT
            }
        } else {
            // Primary container = MainActivity (picker); Secondary container = guest app
            primaryContainerRatio = (1f - appFraction).coerceIn(0.2f, 0.8f)
            direction = if (config.primaryAppSide == SplitSide.LEFT) {
                // Guest app on LEFT, picker on RIGHT -> primary on right
                SplitAttributes.LayoutDirection.RIGHT_TO_LEFT
            } else {
                // Picker on LEFT, guest app on RIGHT -> primary on left
                SplitAttributes.LayoutDirection.LEFT_TO_RIGHT
            }
        }

        val builder = SplitAttributes.Builder()
            .setSplitType(SplitAttributes.SplitType.ratio(primaryContainerRatio))
            .setLayoutDirection(direction)

        runCatching {
            val divider = DividerAttributes.FixedDividerAttributes.Builder()
                .setColor(Color.parseColor("#334155"))
                .setWidthDp(2)
                .build()
            builder.setDividerAttributes(divider)
        }
        return builder.build()
    }
}
