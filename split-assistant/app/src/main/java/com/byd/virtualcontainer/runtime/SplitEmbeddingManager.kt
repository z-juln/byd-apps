package com.byd.virtualcontainer.runtime

import android.app.Activity
import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import androidx.window.WindowSdkExtensions
import androidx.window.embedding.ActivityEmbeddingController
import androidx.window.embedding.DividerAttributes
import androidx.window.embedding.RuleController
import androidx.window.embedding.SplitAttributes
import androidx.window.embedding.SplitController
import androidx.window.embedding.SplitInfo
import androidx.window.embedding.SplitPairFilter
import androidx.window.embedding.SplitPairRule
import androidx.window.embedding.SplitRule
import androidx.window.embedding.setLaunchingActivityStack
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
    private val embeddingController: ActivityEmbeddingController by lazy {
        ActivityEmbeddingController.getInstance(context)
    }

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
            val pairRule = SplitPairRule.Builder(buildMainWithGuestFilters())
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
        if (!config.twoAppsActive) {
            installRulesIfNeeded()
        }
        val targetAttrs = buildSplitAttributes(config)
        activeSplits.forEach { splitInfo ->
            runCatching {
                splitController.updateSplitAttributes(splitInfo, targetAttrs)
            }
        }
    }

    fun setPairRulesEnabled(enabled: Boolean) {
        if (!isSupported()) return
        runCatching {
            if (enabled) {
                rulesInstalled = false
                installRulesIfNeeded()
            } else {
                ruleController.clearRules()
                rulesInstalled = false
            }
        }
    }

    private fun buildMainWithGuestFilters(): Set<SplitPairFilter> {
        val pkg = context.packageName
        val mainComponent = ComponentName(pkg, MainActivity::class.java.name)
        val filters = LinkedHashSet<SplitPairFilter>()
        for (index in 0 until 10) {
            filters.add(
                SplitPairFilter(
                    mainComponent,
                    ComponentName(pkg, "top.niunaijun.blackbox.proxy.ProxyActivity\$P$index"),
                    null,
                ),
            )
            filters.add(
                SplitPairFilter(
                    mainComponent,
                    ComponentName(pkg, "top.niunaijun.blackbox.proxy.TransparentProxyActivity\$P$index"),
                    null,
                ),
            )
        }
        return filters
    }

    internal fun buildSplitAttributes(config: WorkspaceSplitConfig): SplitAttributes {
        if (config.primaryAppRatio.isFullScreen) {
            return SplitAttributes.Builder()
                .setSplitType(SplitAttributes.SplitType.SPLIT_TYPE_EXPAND)
                .build()
        }

        // Secondary container ALWAYS hosts the first guest app (primaryAppPkg).
        // Primary container hosts MainActivity (picker) or the second guest app (secondaryAppPkg).
        val appFraction = config.primaryAppRatio.fraction
        val primaryContainerRatio = (1f - appFraction).coerceIn(0.2f, 0.8f)
        val direction = if (config.primaryAppSide == SplitSide.LEFT) {
            // First guest app on LEFT -> primary container on RIGHT
            SplitAttributes.LayoutDirection.RIGHT_TO_LEFT
        } else {
            // First guest app on RIGHT -> primary container on LEFT
            SplitAttributes.LayoutDirection.LEFT_TO_RIGHT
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
