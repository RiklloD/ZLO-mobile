package com.zlo.mobile.feature.inbox.domain

import com.zlo.mobile.core.model.ProviderCatalogResponse
import com.zlo.mobile.core.model.ProviderInfo

data class RouteSelection(
    val provider: String? = null,
    val model: String? = null,
    val effort: String? = null,
)

object ModelCatalog {

    /**
     * Authenticated providers the user hasn't hidden, each with hidden models
     * removed. Providers left with no models are kept (the provider picks its own).
     */
    fun visibleProviders(catalog: ProviderCatalogResponse): List<ProviderInfo> {
        val picker = catalog.picker
        val hiddenProviders = picker?.hiddenProviders.orEmpty().toSet()
        val hiddenModels = picker?.hiddenModels.orEmpty().map { it.provider to it.model }.toSet()
        return catalog.providers
            .filter { it.authenticated && it.provider !in hiddenProviders }
            .map { p -> p.copy(models = p.models.filter { (p.provider to it) !in hiddenModels }) }
    }

    /**
     * Starting selection for a profile: its default provider/model when still
     * visible, otherwise the first visible provider and model.
     */
    fun defaultSelection(
        providers: List<ProviderInfo>,
        defaultProvider: String?,
        defaultModel: String?,
    ): RouteSelection {
        val provider = providers.firstOrNull { it.provider == defaultProvider } ?: providers.firstOrNull()
            ?: return RouteSelection(defaultProvider, defaultModel, null)
        val model = defaultModel?.takeIf { it in provider.models } ?: provider.models.firstOrNull()
        return RouteSelection(provider.provider, model, null)
    }

    /**
     * True when [selection] differs from the profile defaults, so the new thread
     * needs an explicit `setThreadRoute`.
     */
    fun isOverride(selection: RouteSelection, defaultProvider: String?, defaultModel: String?): Boolean =
        selection.effort != null ||
            (selection.provider != null && selection.provider != defaultProvider) ||
            (selection.model != null && selection.model != defaultModel)

    fun supportsWorktrees(providers: List<ProviderInfo>, provider: String?): Boolean =
        providers.firstOrNull { it.provider == provider }?.worktrees == true
}
