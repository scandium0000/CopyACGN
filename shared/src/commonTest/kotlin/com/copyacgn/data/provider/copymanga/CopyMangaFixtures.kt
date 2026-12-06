package com.copyacgn.data.provider.copymanga

internal object CopyMangaFixtures {
    fun mangaPage(total: Int = 2) = envelope("""
        {"total":$total,"list":[
          {"path_word":"star-library","name":"星海書庫","cover":"https://cdn.test/star.webp","author":[{"name":"作者甲"}],"status":{"display":"连载中"}},
          {"path_word":"second-comic","name":"第二部作品","cover":"http://insecure.test/cover.jpg","author":[]}
        ]}
    """)
    fun novelPage(total: Int = 1) = envelope("""
        {"total":$total,"list":[{"path_word":"moon-index","name":"月光索引","cover":"//cdn.test/moon.webp","author":[{"name":"作者乙"}],"status":{"display":"已完结"}}]}
    """)
    val mangaDetail = envelope("""
        {"comic":{"path_word":"star-library","name":"星海書庫","brief":"一段雲端簡介。","cover":"https://cdn.test/star.webp","author":[{"name":"作者甲"}],"theme":[{"name":"奇幻"},{"name":"校園"}],"status":{"display":"连载中"}},"groups":{"default":{"path_word":"default","name":"默认","count":2}}}
    """)
    val mangaChapters = envelope("""
        {"total":2,"list":[{"uuid":"chapter-b","name":"第二章","index":1},{"uuid":"chapter-a","name":"第一章","index":0}]}
    """)
    val novelDetail = envelope("""
        {"book":{"path_word":"moon-index","name":"月光索引","brief":"小說簡介。","cover":"https://cdn.test/moon.webp","author":[{"name":"作者乙"}],"theme":[{"name":"懸疑"}],"status":{"display":"已完结"}}}
    """)
    val novelVolumes = envelope("""
        {"list":[{"id":"volume-2","name":"第二卷","index":1},{"id":"volume-1","name":"第一卷","index":0}]}
    """)
    private fun envelope(results: String) = """{"code":200,"message":"ok","results":$results}"""
}
