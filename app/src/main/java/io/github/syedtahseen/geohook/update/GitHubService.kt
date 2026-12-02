package io.github.syedtahseen.geohook.update

import retrofit2.Call
import retrofit2.http.GET

interface GitHubService {

    @GET("releases/latest")
    fun getLatestRelease(): Call<GitHubRelease>
}
