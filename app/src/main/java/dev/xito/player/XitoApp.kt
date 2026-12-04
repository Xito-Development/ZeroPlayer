package dev.xito.player

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.crossfade
import coil3.video.VideoFrameDecoder
import dev.xito.player.data.I18n
import dev.xito.player.data.Library
import dev.xito.player.data.Prefs
import dev.xito.player.playback.Player

import kotlinx.coroutines.launch

class XitoApp : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        dev.xito.player.features.Diag.init(this)
        I18n.init(this)
        Prefs.init(this)
        dev.xito.player.features.DataSaver.init(this)
        dev.xito.player.features.IntroDetector.init(this)
        Library.init(this)
        dev.xito.player.features.MusicLists.init(this)
        dev.xito.player.features.DiscordPresence.init(this)
        dev.xito.player.transfer.Transfer.init(this)
        dev.xito.player.features.MusicHistory.init(this)
        dev.xito.player.features.SmartPlayback.init(this)
        dev.xito.player.features.Scrobbler.init(this)
        // Deja listo lo que YouTube pide antes de la primera canción (en segundo plano).
        Thread { dev.xito.player.features.FastYouTube.warmUp() }.start()
        dev.xito.player.features.VoiceAssistant.init(this)
        Player.init(this)
        dev.xito.player.features.TvLink.init(this)
        // Tus dispositivos (2.26): pasar la música entre ellos.
        dev.xito.player.features.Devices.init(this)
        // Teclado físico: atajos (2.26).
        dev.xito.player.features.HardKeys.init(this)
        // Fallos de las actualizaciones, al diagnóstico.
        kotlinx.coroutines.MainScope().launch { dev.xito.player.data.Updater.state.collect { if (it is dev.xito.player.data.Updater.State.Failed) dev.xito.player.features.Diag.e("updater", it.reason) } }
        dev.xito.player.features.CarLink.init(this)
        // Control remoto web: si lo dejaste encendido, se vuelve a encender.
        if (dev.xito.player.features.WebRemote.autoStart) dev.xito.player.features.WebRemote.start(this)
        if (dev.xito.player.features.WebRemote.cloudAutoStart) dev.xito.player.features.WebRemote.startCloud(this)
        // Encender el mando desde la web (si alguna vez se usó por internet).
        if (Prefs.getString("webCloudSecret")?.length == 64) dev.xito.player.features.WebRemoteWorker.schedule(this)
    }

    /** Cargador de imágenes capaz de sacar la miniatura de un vídeo. */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                // Descargas de imágenes de internet, identificándose (algunos servidores, como Wikimedia, rechazan las anónimas).
                add(coil3.network.okhttp.OkHttpNetworkFetcherFactory(callFactory = {
                    okhttp3.OkHttpClient.Builder().addInterceptor { c ->
                        c.proceed(c.request().newBuilder().header("User-Agent", "ZeroPlayer (https://github.com/Xito-Development/ZeroPlayer)").build())
                    }.build()
                }))
                add(dev.xito.player.data.VideoThumbs.FetcherFactory(context.applicationContext as android.content.Context))
                add(dev.xito.player.data.VideoThumbs.KeyerImpl())
                add(VideoFrameDecoder.Factory())
                // Ahorro de datos: las imágenes de internet solo salen si ya estaban guardadas.
                add(coil3.intercept.Interceptor { chain ->
                    val r = chain.request
                    val d = r.data
                    val net = (d is String && d.startsWith("http")) || (d is android.net.Uri && d.scheme?.startsWith("http") == true) || (d is coil3.Uri && d.scheme?.startsWith("http") == true)
                    if (net && dev.xito.player.features.DataSaver.blockImages()) chain.withRequest(r.newBuilder().networkCachePolicy(coil3.request.CachePolicy.DISABLED).build()).proceed()
                    else chain.proceed()
                })
            }
            .crossfade(true)
            .build()
}
