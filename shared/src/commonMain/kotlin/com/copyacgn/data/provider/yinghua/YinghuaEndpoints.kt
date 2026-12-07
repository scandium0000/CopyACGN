package com.copyacgn.data.provider.yinghua

import com.copyacgn.data.cloud.CloudChannel
import com.copyacgn.data.cloud.CloudEndpoint

/** HTTPS origins for Sakura-layout public HTML metadata adapters. */
internal object YinghuaEndpoints {
    val channel: CloudChannel = forSource("yinghua", "https://yinghuadongman.org.cn")

    fun forSource(sourceId: String, baseUrl: String): CloudChannel = CloudChannel(
        id = "$sourceId-public-html",
        endpoints = listOf(CloudEndpoint(baseUrl)),
        headers = mapOf("User-Agent" to "CopyACGN/0.1 (public metadata reader)"),
    )
}
