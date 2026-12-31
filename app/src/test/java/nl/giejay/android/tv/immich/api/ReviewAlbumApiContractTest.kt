package nl.giejay.android.tv.immich.api

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Before
import org.junit.Test

class ReviewAlbumApiContractTest {
    private lateinit var server: MockWebServer
    private lateinit var client: ApiClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = ApiClient(ApiClientConfig(server.url("").toString().removeSuffix("/"), "review-key", false, false))
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun addingExistingClipSendsOnlyAlbumAndAssetIds() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""[{"id":"clip-1","success":true}]"""))
        assertThat(client.addAssetToAlbum("album-1", "clip-1").isRight()).isTrue()
        val request = server.takeRequest()
        assertThat(request.method).isEqualTo("PUT")
        assertThat(request.path).isEqualTo("/api/albums/album-1/assets")
        assertThat(request.getHeader("x-api-key")).isEqualTo("review-key")
        assertThat(Json.parseToJsonElement(request.body.readUtf8()))
            .isEqualTo(Json.parseToJsonElement("""{"ids":["clip-1"]}"""))
    }

    @Test
    fun alreadyInAlbumIsSafeButPermissionFailureAndWrongAssetAreNotSuccess() = runTest {
        server.enqueue(MockResponse().setResponseCode(200)
            .setBody("""[{"id":"clip-1","success":false,"error":"duplicate"}]"""))
        assertThat(client.addAssetToAlbum("album-1", "clip-1").isRight()).isTrue()
        server.enqueue(MockResponse().setResponseCode(200)
            .setBody("""[{"id":"clip-1","success":false,"error":"no_permission"}]"""))
        assertThat(client.addAssetToAlbum("album-1", "clip-1").isLeft()).isTrue()
        server.enqueue(MockResponse().setResponseCode(200).setBody("""[{"id":"other","success":true}]"""))
        assertThat(client.addAssetToAlbum("album-1", "clip-1").isLeft()).isTrue()
        server.enqueue(MockResponse().setResponseCode(403))
        assertThat(client.addAssetToAlbum("album-1", "clip-1").isLeft()).isTrue()
    }
}
