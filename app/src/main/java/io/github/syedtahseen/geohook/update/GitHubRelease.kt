package io.github.syedtahseen.geohook.update

import com.google.gson.annotations.SerializedName

class GitHubRelease {

    @SerializedName("tag_name")
    var tagName: String? = null

    @SerializedName("name")
    var name: String? = null

    @SerializedName("published_at")
    var publishedAt: String? = null

    @SerializedName("assets")
    var assets: List<Asset>? = null

    @SerializedName("body")
    var body: String? = null

    class Asset {

        @SerializedName("name")
        var name: String? = null

        @SerializedName("browser_download_url")
        var browserDownloadUrl: String? = null
    }
}
