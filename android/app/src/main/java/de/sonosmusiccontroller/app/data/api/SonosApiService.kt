package de.sonosmusiccontroller.app.data.api

import de.sonosmusiccontroller.app.data.model.AddQueueRequest
import de.sonosmusiccontroller.app.data.model.AmazonAuthBeginResponse
import de.sonosmusiccontroller.app.data.model.AmazonAuthStatus
import de.sonosmusiccontroller.app.data.model.CreateFavoriteRequest
import de.sonosmusiccontroller.app.data.model.CreateGroupRequest
import de.sonosmusiccontroller.app.data.model.CreateRadioRequest
import de.sonosmusiccontroller.app.data.model.DeviceInfo
import de.sonosmusiccontroller.app.data.model.DeviceListResponse
import de.sonosmusiccontroller.app.data.model.DeviceStatus
import de.sonosmusiccontroller.app.data.model.FavoriteItem
import de.sonosmusiccontroller.app.data.model.FavoritesResponse
import de.sonosmusiccontroller.app.data.model.HealthResponse
import de.sonosmusiccontroller.app.data.model.ImportSonosRadioResponse
import de.sonosmusiccontroller.app.data.model.LocalMediaResponse
import de.sonosmusiccontroller.app.data.model.LocalMediaScanResponse
import de.sonosmusiccontroller.app.data.model.ManualDeviceRequest
import de.sonosmusiccontroller.app.data.model.ModeRequest
import de.sonosmusiccontroller.app.data.model.MusicListResponse
import de.sonosmusiccontroller.app.data.model.MusicServicesResponse
import de.sonosmusiccontroller.app.data.model.MuteRequest
import de.sonosmusiccontroller.app.data.model.OkResponse
import de.sonosmusiccontroller.app.data.model.PlayFavoriteRequest
import de.sonosmusiccontroller.app.data.model.PlayLocalMediaRequest
import de.sonosmusiccontroller.app.data.model.PlayMusicRequest
import de.sonosmusiccontroller.app.data.model.PlayRadioRequest
import de.sonosmusiccontroller.app.data.model.PlayResult
import de.sonosmusiccontroller.app.data.model.QueueMutationResponse
import de.sonosmusiccontroller.app.data.model.QueuePlayRequest
import de.sonosmusiccontroller.app.data.model.QueueReorderRequest
import de.sonosmusiccontroller.app.data.model.QueueResponse
import de.sonosmusiccontroller.app.data.model.RadioListResponse
import de.sonosmusiccontroller.app.data.model.RadioStation
import de.sonosmusiccontroller.app.data.model.RecentPlaysResponse
import de.sonosmusiccontroller.app.data.model.SaveQueueRequest
import de.sonosmusiccontroller.app.data.model.SaveQueueResponse
import de.sonosmusiccontroller.app.data.model.SeekRequest
import de.sonosmusiccontroller.app.data.model.SleepTimerRequest
import de.sonosmusiccontroller.app.data.model.SoundSettings
import de.sonosmusiccontroller.app.data.model.SpeakerGroup
import de.sonosmusiccontroller.app.data.model.UpdateFavoriteRequest
import de.sonosmusiccontroller.app.data.model.UpdateRadioRequest
import de.sonosmusiccontroller.app.data.model.UpdateSoundRequest
import de.sonosmusiccontroller.app.data.model.ValidateRadioRequest
import de.sonosmusiccontroller.app.data.model.ValidateRadioResponse
import de.sonosmusiccontroller.app.data.model.VolumeRequest
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

interface SonosApiService {

    // Health (public)
    @GET("api/v1/health")
    suspend fun getHealth(): HealthResponse

    // Devices & Groups
    @GET("api/v1/devices")
    suspend fun getDevices(): DeviceListResponse

    @POST("api/v1/devices/discover")
    suspend fun discoverDevices(): DeviceListResponse

    @POST("api/v1/devices/manual")
    suspend fun addManualDevice(@Body request: ManualDeviceRequest): DeviceInfo

    @DELETE("api/v1/devices/manual/{device_id}")
    suspend fun removeManualDevice(@Path("device_id") deviceId: String): OkResponse

    @GET("api/v1/devices/{id}/status")
    suspend fun getDeviceStatus(@Path("id") deviceId: String): DeviceStatus

    @GET("api/v1/devices/{id}/sound")
    suspend fun getSoundSettings(@Path("id") deviceId: String): SoundSettings

    @PUT("api/v1/devices/{id}/sound")
    suspend fun updateSoundSettings(
        @Path("id") deviceId: String,
        @Body request: UpdateSoundRequest,
    ): SoundSettings

    @POST("api/v1/groups")
    suspend fun createGroup(@Body request: CreateGroupRequest): SpeakerGroup

    @POST("api/v1/groups/{coordinator_id}/members/{device_id}/remove")
    suspend fun removeGroupMember(
        @Path("coordinator_id") coordinatorId: String,
        @Path("device_id") deviceId: String,
    ): OkResponse

    @PUT("api/v1/groups/{coordinator_id}/volume")
    suspend fun setGroupVolume(
        @Path("coordinator_id") coordinatorId: String,
        @Body request: VolumeRequest,
    ): OkResponse

    @PUT("api/v1/groups/{coordinator_id}/mute")
    suspend fun setGroupMute(
        @Path("coordinator_id") coordinatorId: String,
        @Body request: MuteRequest,
    ): OkResponse

    // Playback Control
    @POST("api/v1/devices/{id}/play")
    suspend fun play(@Path("id") deviceId: String): DeviceStatus

    @POST("api/v1/devices/{id}/pause")
    suspend fun pause(@Path("id") deviceId: String): DeviceStatus

    @POST("api/v1/devices/{id}/stop")
    suspend fun stop(@Path("id") deviceId: String): DeviceStatus

    @POST("api/v1/devices/{id}/next")
    suspend fun next(@Path("id") deviceId: String): DeviceStatus

    @POST("api/v1/devices/{id}/previous")
    suspend fun previous(@Path("id") deviceId: String): DeviceStatus

    @POST("api/v1/devices/{id}/seek")
    suspend fun seek(
        @Path("id") deviceId: String,
        @Body request: SeekRequest,
    ): DeviceStatus

    @PUT("api/v1/devices/{id}/volume")
    suspend fun setVolume(
        @Path("id") deviceId: String,
        @Body request: VolumeRequest,
    ): DeviceStatus

    @PUT("api/v1/devices/{id}/mute")
    suspend fun setMute(
        @Path("id") deviceId: String,
        @Body request: MuteRequest,
    ): DeviceStatus

    @PUT("api/v1/devices/{id}/mode")
    suspend fun setMode(
        @Path("id") deviceId: String,
        @Body request: ModeRequest,
    ): DeviceStatus

    @PUT("api/v1/devices/{id}/sleep-timer")
    suspend fun setSleepTimer(
        @Path("id") deviceId: String,
        @Body request: SleepTimerRequest,
    ): DeviceStatus

    // Queue
    @GET("api/v1/devices/{id}/queue")
    suspend fun getQueue(
        @Path("id") deviceId: String,
        @Query("start") start: Int = 0,
        @Query("count") count: Int = 100,
    ): QueueResponse

    @POST("api/v1/devices/{id}/queue")
    suspend fun addToQueue(
        @Path("id") deviceId: String,
        @Body request: AddQueueRequest,
    ): QueueMutationResponse

    @POST("api/v1/devices/{id}/queue/play")
    suspend fun playQueueItem(
        @Path("id") deviceId: String,
        @Body request: QueuePlayRequest,
    ): DeviceStatus

    @POST("api/v1/devices/{id}/queue/reorder")
    suspend fun reorderQueue(
        @Path("id") deviceId: String,
        @Body request: QueueReorderRequest,
    ): QueueResponse

    @DELETE("api/v1/devices/{id}/queue/{index}")
    suspend fun removeQueueItem(
        @Path("id") deviceId: String,
        @Path("index") index: Int,
    ): QueueResponse

    @DELETE("api/v1/devices/{id}/queue")
    suspend fun clearQueue(@Path("id") deviceId: String): OkResponse

    @POST("api/v1/devices/{id}/queue/save")
    suspend fun saveQueue(
        @Path("id") deviceId: String,
        @Body request: SaveQueueRequest,
    ): SaveQueueResponse

    // Amazon Music Auth
    @GET("api/v1/auth/amazon/status")
    suspend fun getAmazonAuthStatus(): AmazonAuthStatus

    @POST("api/v1/auth/amazon/begin")
    suspend fun beginAmazonAuth(): AmazonAuthBeginResponse

    @POST("api/v1/auth/amazon/complete")
    suspend fun completeAmazonAuth(): AmazonAuthStatus

    @POST("api/v1/auth/amazon/logout")
    suspend fun logoutAmazonAuth(): OkResponse

    // Music Services, Search, Browse & Playback
    @GET("api/v1/music/services")
    suspend fun getMusicServices(): MusicServicesResponse

    @GET("api/v1/music/search")
    suspend fun searchMusic(
        @Query("q") query: String,
        @Query("category") category: String = "all",
        @Query("index") index: Int = 0,
        @Query("count") count: Int = 30,
        @Query("service") service: String = "amazon",
    ): MusicListResponse

    @GET("api/v1/music/browse")
    suspend fun browseMusic(
        @Query("item_id") itemId: String = "root",
        @Query("index") index: Int = 0,
        @Query("count") count: Int = 50,
        @Query("service") service: String = "amazon",
    ): MusicListResponse

    @POST("api/v1/music/play")
    suspend fun playMusic(@Body request: PlayMusicRequest): PlayResult

    // Favorites & Recent Plays
    @GET("api/v1/favorites")
    suspend fun getFavorites(): FavoritesResponse

    @POST("api/v1/favorites")
    suspend fun createFavorite(@Body request: CreateFavoriteRequest): FavoriteItem

    @PUT("api/v1/favorites/{fav_id}")
    suspend fun updateFavorite(
        @Path("fav_id") favoriteId: String,
        @Body request: UpdateFavoriteRequest,
    ): FavoriteItem

    @DELETE("api/v1/favorites/{fav_id}")
    suspend fun deleteFavorite(@Path("fav_id") favoriteId: String): OkResponse

    @POST("api/v1/favorites/play")
    suspend fun playFavorite(@Body request: PlayFavoriteRequest): PlayResult

    @GET("api/v1/recent")
    suspend fun getRecent(@Query("limit") limit: Int = 20): RecentPlaysResponse

    // Internet Radio
    @GET("api/v1/radio")
    suspend fun getRadioStations(): RadioListResponse

    @POST("api/v1/radio")
    suspend fun createRadioStation(@Body request: CreateRadioRequest): RadioStation

    @PUT("api/v1/radio/{station_id}")
    suspend fun updateRadioStation(
        @Path("station_id") stationId: String,
        @Body request: UpdateRadioRequest,
    ): RadioStation

    @DELETE("api/v1/radio/{station_id}")
    suspend fun deleteRadioStation(@Path("station_id") stationId: String): OkResponse

    @POST("api/v1/radio/validate")
    suspend fun validateRadioStream(@Body request: ValidateRadioRequest): ValidateRadioResponse

    @POST("api/v1/radio/play")
    suspend fun playRadio(@Body request: PlayRadioRequest): PlayResult

    @POST("api/v1/radio/import-sonos")
    suspend fun importSonosRadio(): ImportSonosRadioResponse

    // Local Media
    @GET("api/v1/local-media")
    suspend fun getLocalMedia(
        @Query("q") query: String = "",
        @Query("index") index: Int = 0,
        @Query("count") count: Int = 100,
    ): LocalMediaResponse

    @POST("api/v1/local-media/scan")
    suspend fun scanLocalMedia(): LocalMediaScanResponse

    @POST("api/v1/local-media/play")
    suspend fun playLocalMedia(@Body request: PlayLocalMediaRequest): PlayResult
}
