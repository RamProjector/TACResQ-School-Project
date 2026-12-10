package com.tacresq.app.data.remote

import okhttp3.ResponseBody
import retrofit2.Response

/** Authenticated, read-only access to versioned offline basemap objects in Supabase Storage. */
interface TacOfflineMapApi {
    suspend fun downloadOfflineMapObject(path: String): Response<ResponseBody>
}
