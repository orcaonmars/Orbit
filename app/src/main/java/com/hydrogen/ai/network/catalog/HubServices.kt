package com.hydrogen.ai.network.catalog

import android.net.Network
import java.net.HttpURLConnection
import java.net.URL

/** One anonymous catalog for the open profile. File transfers stay on the network checked by the worker. */
internal class HubServices(
    val catalog: HuggingFaceCatalog = HuggingFaceCatalog(),
    val preview: CatalogHeaderPreview = CatalogHeaderPreview(),
    val connect: (Network, URL) -> HttpURLConnection = { network, url -> network.openConnection(url) as HttpURLConnection }
)
