package com.copyacgn.data.provider.yinghua

/** Hand-authored structural fixtures; no player scripts or third-party page assets are redistributed. */
internal object YinghuaFixtures {
    val catalog = """
        <!doctype html><html><body>
        <article class="u-movie">
          <a href="/p/71106/" title="诡异降临：我成了移动庇护所">
            <div class="list-poster"><img class="thumb" data-original="https://img.example.com/cover-a.jpg"></div>
            <h2>诡异降临：我成了移动庇护所</h2>
          </a>
          <div class="zhuangtai"><span>第22集</span></div>
        </article>
        <article class="u-movie">
          <a href="/p/64368/"><img src="https://img.example.com/cover-b.jpg"><h2>名侦探柯南</h2></a>
        </article>
        <article class="u-movie">
          <a href="/p/70000/" title="无安全封面"><img src="http://img.example.com/not-accepted.jpg"></a>
        </article>
        </body></html>
    """.trimIndent()

    val search = """
        <!doctype html><html><body><article class="u-movie">
        <a href="/p/64368/" title="名侦探柯南"><img data-original="https://img.example.com/cover-b.jpg"></a>
        </article></body></html>
    """.trimIndent()

    const val emptySearch = "<!doctype html><html><body><p>没有找到相关作品</p></body></html>"

    val detail = """
        <!doctype html><html><head><meta name="keywords" content="诡异降临：我成了移动庇护所"></head><body>
        <h1 class="article-title">诡异降临：我成了移动庇护所在线观看</h1>
        <article class="article-content">
          <div class="video_box">
            <div class="video_img"><img alt="诡异降临：我成了移动庇护所" src="https://img.example.com/cover-a.jpg"></div>
            <div class="video_info">
              <h4><strong>名称:</strong>【诡异降临：我成了移动庇护所】</h4><br>
              <strong>主演:</strong>测试演员A、测试演员B<br>
              <strong>类型:</strong>中国动漫<br>
              <strong>国家/地区:</strong>中国大陆<br>
              <strong>语言:</strong>普通话<br>
              <strong>首播:</strong>2026-12-06<br>
              <strong>评分:</strong>1.0
            </div>
          </div>
          <h4 class="ctitle"><strong>线路二在线播放:</strong></h4>
          <div class="video_list_li"><div class="vlink">
            <a href="/v/71106-1-1/">第1集</a>
            <a href="/v/71106-1-2/">第2集</a>
            <a href="/v/71106-2-1/">线路二 第1集</a>
            <a href="/v/99999-1-1/">其他作品链接</a>
          </div></div>
          <h4 class="ctitle"><strong>剧情简介:</strong></h4>
          <p class="jianjie"><span>用于解析回归测试的原创剧情简介。</span></p>
        </article>
        </body></html>
    """.trimIndent()

    const val malformed = "<!doctype html><html><body><article class=\"u-movie\"><a href=\"javascript:alert(1)\">无效</a></article></body></html>"
}
