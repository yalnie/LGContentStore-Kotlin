package com.webos.app.discovery.data.network

import com.webos.app.discovery.data.model.AppBaseInfoResponse
import com.webos.app.discovery.data.model.AppDetailResponse
import com.webos.app.discovery.data.model.AppInstallResponse
import com.webos.app.discovery.data.model.AppstoreAppsResponse
import com.webos.app.discovery.data.model.AppstoreCategoryResponse
import com.webos.app.discovery.data.model.RatingSubmissionResponse
import com.webos.app.discovery.data.model.RecommendedAppsResponse
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query

interface SdpApiService {

    @GET("rest/appstore/v6.0/app/install")
    suspend fun getAppInstallMetadata(
        @Query("app_id") appId: String,
        @Query("stub") stub: String? = null
    ): AppInstallResponse

    @GET("rest/appstore/v6.0/app/appBaseInfo")
    suspend fun getAppBaseInfo(
        @Query("app_id") appId: String
    ): AppBaseInfoResponse

    @GET("rest/appstore/v6.0/app/app")
    suspend fun getAppDetail(
        @Query("app_id") appId: String
    ): AppDetailResponse

    @POST("rest/appstore/v6.0/app/eval_app")
    suspend fun submitAppRating(
        @Query("app_id") appId: String,
        @Query("evaluation_point") point: Int
    ): RatingSubmissionResponse

    @GET("rest/appstore/v6.0/app/recommendedapp")
    suspend fun getRecommendedApps(
        @Query("app_id") appId: String
    ): RecommendedAppsResponse

    @GET("rest/appstore/v6.0/appstoreapps/category")
    suspend fun getAppstoreCategories(): AppstoreCategoryResponse

    @GET("rest/appstore/v6.0/appstoreapps/applist")
    suspend fun getAppstoreApps(
        @Query("category_id") categoryId: String = "000100",
        @Query("rank_type") rankType: Int = 5,
        @Query("start_idx") startIdx: Int = 1,
        @Query("item_cnt") itemCount: Int = 48
    ): AppstoreAppsResponse

}
