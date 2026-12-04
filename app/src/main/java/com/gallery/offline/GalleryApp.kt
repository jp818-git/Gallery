package com.gallery.offline

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.video.VideoFrameDecoder

class GalleryApp : Application(), SingletonImageLoader.Factory {
    // Lazy, on-demand thumbnails; video frames are decoded locally. No network fetcher is on the classpath.
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context).components { add(VideoFrameDecoder.Factory()) }.build()
}
