package com.copyacgn.data.provider.yinghua

import com.copyacgn.data.cloud.CloudChannel
import com.copyacgn.data.cloud.CloudEndpoint

/** User-confirmed development origin. Availability and content rights are separate gates. */
internal object YinghuaEndpoints {
    val channel = CloudChannel(
        id = "yinghua-public-html",
        endpoints = listOf(CloudEndpoint("https://yinghuadongman.org.cn")),
        headers = mapOf("User-Agent" to "CopyACGN/0.1 (public metadata reader)"),
    )
}
