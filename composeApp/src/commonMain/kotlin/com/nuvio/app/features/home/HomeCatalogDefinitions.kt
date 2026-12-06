package com.nuvio.app.features.home

import com.nuvio.app.core.i18n.localizedMediaTypeLabel
import com.nuvio.app.features.addons.AddonCatalog
import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.catalog.supportsPagination

data class HomeCatalogDefinition(
    val key: String,
    val defaultTitle: String,
    val catalogName: String,
    val addonName: String,
    val manifestUrl: String,
    val type: String,
    val catalogId: String,
    val supportsPagination: Boolean,
    val descriptorSignature: String,
    val serverConnectionId: String? = null,
) {
    val cacheKey: String
        get() = "$key|$descriptorSignature"

    fun titleFor(showCatalogType: Boolean): String =
        if (showCatalogType) defaultTitle else catalogName
}

fun buildAddonCatalogRefreshSignature(addons: List<ManagedAddon>): List<String> =
    addons.enabledAddons().map { addon ->
        val signature = CatalogDescriptorSignature()
        signature.addAddon(addon)
        addon.manifest?.let { manifest ->
            signature.addManifest(manifest)
            manifest.catalogs.forEach(signature::addCatalog)
        }
        signature.value()
    }.sorted()

/**
 * Home LePix hanya berisi baris IDLIX. Isi [addons] sengaja diabaikan supaya
 * tanda tangan pemanggil lama (HomeRepository, HomeCatalogSettingsRepository)
 * tidak berubah; definisi server juga tidak lagi ditambahkan di sini.
 */
fun buildHomeCatalogDefinitions(addons: List<ManagedAddon>): List<HomeCatalogDefinition> =
    listOf(
        idlixHomeDefinition(
            key = "idlix:home",
            catalogId = "home",
            type = "movie",
            title = "Pilihan IDLIX",
            supportsPagination = false,
        ),
        idlixHomeDefinition(
            key = "idlix:trending",
            catalogId = "trending",
            type = "movie",
            title = "Trending",
            supportsPagination = false,
        ),
        idlixHomeDefinition(
            key = "idlix:popular-movie",
            catalogId = "popular-movie",
            type = "movie",
            title = "Film Populer",
            supportsPagination = true,
        ),
        idlixHomeDefinition(
            key = "idlix:popular-series",
            catalogId = "popular-series",
            type = "series",
            title = "Series Populer",
            supportsPagination = true,
        ),
        idlixHomeDefinition(
            key = "idlix:latest-movie",
            catalogId = "latest-movie",
            type = "movie",
            title = "Film Terbaru",
            supportsPagination = true,
        ),
        idlixHomeDefinition(
            key = "idlix:latest-series",
            catalogId = "latest-series",
            type = "series",
            title = "Series Terbaru",
            supportsPagination = true,
        ),
    )

private fun idlixHomeDefinition(
    key: String,
    catalogId: String,
    type: String,
    title: String,
    supportsPagination: Boolean,
): HomeCatalogDefinition = HomeCatalogDefinition(
    key = key,
    defaultTitle = title,
    catalogName = title,
    addonName = "IDLIX",
    manifestUrl = "idlix://local",
    type = type,
    catalogId = catalogId,
    supportsPagination = supportsPagination,
    descriptorSignature = key,
)

private fun buildHomeCatalogDescriptorSignature(
    addon: ManagedAddon,
    manifest: AddonManifest,
    catalog: AddonCatalog,
): String {
    val signature = CatalogDescriptorSignature()
    signature.addAddon(addon)
    signature.addManifest(manifest)
    signature.addCatalog(catalog)
    return signature.value()
}

private class CatalogDescriptorSignature {
    private var hash = -3750763034362895579L

    fun add(value: String?) {
        val text = value.orEmpty()
        mix(text.length)
        text.forEach { character -> mix(character.code) }
    }

    fun add(value: Boolean) {
        mix(if (value) 1 else 0)
    }

    fun add(value: Int?) {
        mix(value ?: Int.MIN_VALUE)
    }

    fun addAddon(addon: ManagedAddon) {
        add(addon.userSetName)
        add(addon.enabled)
        add(addon.isRefreshing)
        add(addon.errorMessage)
        add(addon.manifestUrl)
    }

    fun addManifest(manifest: AddonManifest) {
        add(manifest.id)
        add(manifest.name)
        add(manifest.version)
        add(manifest.description)
        add(manifest.logoUrl)
        add(manifest.transportUrl)
        manifest.types.forEach(::add)
        manifest.idPrefixes.forEach(::add)
        manifest.resources.forEach { resource ->
            add(resource.name)
            resource.types.forEach(::add)
            resource.idPrefixes.forEach(::add)
        }
        add(manifest.behaviorHints.configurable)
        add(manifest.behaviorHints.configurationRequired)
        add(manifest.behaviorHints.adult)
        add(manifest.behaviorHints.p2p)
    }

    fun addCatalog(catalog: AddonCatalog) {
        add(catalog.type)
        add(catalog.id)
        add(catalog.name)
        add(catalog.supportsPagination())
        catalog.extra.forEach { extra ->
            add(extra.name)
            add(extra.isRequired)
            extra.options.forEach(::add)
            add(extra.optionsLimit)
        }
    }

    fun value(): String = hash.toULong().toString(16)

    private fun mix(value: Int) {
        hash = (hash xor value.toLong()) * 1099511628211L
    }
}

internal fun String.displayLabel(): String = localizedMediaTypeLabel(this)
