package mihon.data.extension.repository

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.supervisorScope
import logcat.LogPriority
import mihon.data.extension.service.ExtensionStoreService
import mihon.domain.extension.model.ChangedExtensionStore
import mihon.domain.extension.model.ExtensionStore
import mihon.domain.extension.model.ExtensionStoreChangedException
import mihon.domain.extension.model.ExtensionStoresRefresh
import mihon.domain.extension.model.FetchedExtensions
import mihon.domain.extension.model.NO_SIGNING_KEY
import mihon.domain.extension.model.canBeRefreshedTo
import mihon.domain.extension.repository.ExtensionStoreRepository
import tachiyomi.core.common.util.system.logcat
import tachiyomi.data.DatabaseHandler

class ExtensionStoreRepositoryImpl(
    private val service: ExtensionStoreService,
    private val handler: DatabaseHandler,
) : ExtensionStoreRepository {
    override suspend fun insert(indexUrl: String): Result<Unit> {
        return service.fetch(indexUrl).mapCatching { upsert(it) }
    }

    override suspend fun insertFromPreference(indexUrl: String, name: String) {
        handler.await {
            extension_storeQueries.upsert(
                indexUrl = indexUrl,
                name = name,
                badgeLabel = name,
                // KMK -->
                signingKey = NO_SIGNING_KEY,
                // KMK <--
                contactWebsite = indexUrl,
                contactDiscord = null,
                isLegacy = false,
                extensionListUrl = null,
            )
        }
    }

    // KMK -->
    override suspend fun refreshAll(): ExtensionStoresRefresh {
        val renamed = mutableMapOf<String, String>()
        val changed = mutableListOf<ChangedExtensionStore>()
        // KMK <--
        try {
            // KMK -->
            for (store in getAll()) {
                val fetched = service.fetch(store.indexUrl).onFailure {
                    logcat(LogPriority.ERROR) { "Extension store refresh failed" }
                }.getOrNull() ?: continue
                try {
                    val applied = handler.await(inTransaction = true) {
                        val current = extension_storeQueries.get(store.indexUrl, ::extensionStoreMapper)
                            .executeAsOneOrNull() ?: return@await false
                        if (current != store) return@await false
                        val destination = extension_storeQueries.get(fetched.indexUrl, ::extensionStoreMapper)
                            .executeAsOneOrNull()
                        if (!current.canBeRefreshedTo(fetched, listOfNotNull(destination))) {
                            throw ExtensionStoreChangedException(ChangedExtensionStore(current, fetched.name))
                        }
                        upsert(fetched)
                        if (current.indexUrl != fetched.indexUrl) extension_storeQueries.delete(current.indexUrl)
                        true
                    }
                    if (applied && store.indexUrl != fetched.indexUrl) renamed[store.indexUrl] = fetched.indexUrl
                } catch (e: ExtensionStoreChangedException) {
                    changed += e.changed
                    logcat(LogPriority.WARN) { "Extension store identity changed" }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    logcat(LogPriority.ERROR) { "Extension store refresh failed" }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            logcat(LogPriority.ERROR) { "Extension store refresh failed" }
        }
        // KMK -->
        return ExtensionStoresRefresh(renamed = renamed, changed = changed)
        // KMK <--
    }

    private suspend fun upsert(store: ExtensionStore) {
        handler.await {
            extension_storeQueries.upsert(
                indexUrl = store.indexUrl,
                name = store.name,
                badgeLabel = store.badgeLabel,
                signingKey = store.signingKey,
                contactWebsite = store.contact.website,
                contactDiscord = store.contact.discord,
                isLegacy = store.isLegacy,
                extensionListUrl = store.extensionListUrl,
            )
        }
    }

    override suspend fun fetchExtensions(
        // KMK -->
        disabledRepos: Set<String>,
    ): FetchedExtensions {
        // KMK <--
        return try {
            supervisorScope {
                // KMK -->
                val results = handler.awaitList {
                    // KMK <--
                    extension_storeQueries.getAll(::extensionStoreMapper)
                }
                    // KMK -->
                    .filterNot { it.indexUrl in disabledRepos }
                    // KMK <--
                    .map { store ->
                        async {
                            service.getExtensions(store).onFailure {
                                this@ExtensionStoreRepositoryImpl.logcat(LogPriority.ERROR) {
                                    "Extension listing failed"
                                }
                            }
                        }
                    }
                    .awaitAll()
                // KMK -->
                FetchedExtensions(
                    extensions = results.flatMap { it.getOrDefault(emptyList()) },
                    changedStores = results.mapNotNull {
                        (it.exceptionOrNull() as? ExtensionStoreChangedException)?.changed
                    },
                )
                // KMK <--
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            logcat(LogPriority.ERROR) { "Extension listing failed" }
            // KMK -->
            FetchedExtensions()
            // KMK <--
        }
    }

    override suspend fun getAll(): List<ExtensionStore> {
        return handler.awaitList { extension_storeQueries.getAll(::extensionStoreMapper) }
    }

    override fun getAllAsFlow(): Flow<List<ExtensionStore>> {
        return handler.subscribeToList { extension_storeQueries.getAll(::extensionStoreMapper) }
    }

    override fun getCountAsFlow(): Flow<Long> {
        return handler.subscribeToOne {
            extension_storeQueries
                .getCount()
        }
    }

    override suspend fun remove(indexUrl: String) {
        handler.await { extension_storeQueries.delete(indexUrl) }
    }

    private fun extensionStoreMapper(
        indexUrl: String,
        name: String,
        badgeLabel: String,
        signingKey: String,
        contactWebsite: String,
        contactDiscord: String?,
        isLegacy: Boolean,
        extensionListUrl: String?,
    ): ExtensionStore = ExtensionStore(
        indexUrl = indexUrl,
        name = name,
        badgeLabel = badgeLabel,
        signingKey = signingKey,
        contact = ExtensionStore.Contact(
            website = contactWebsite,
            discord = contactDiscord,
        ),
        isLegacy = isLegacy,
        extensionListUrl = extensionListUrl,
    )
}
