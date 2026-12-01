package com.example.festivehub;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.request.FutureTarget;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

/** Turns a picked photo into a smaller JPEG. Call it on a background thread. */
final class ImageCompressor {

    private ImageCompressor() {
    }

    static byte[] toJpeg(Context context, Uri uri, int maxSizePx) throws Exception {
        FutureTarget<Bitmap> target = null;
        try {
            // Glide shrinks large photos and also fixes camera rotation
            target = Glide.with(context)
                    .asBitmap()
                    .load(uri)
                    .diskCacheStrategy(DiskCacheStrategy.NONE)
                    .skipMemoryCache(true)
                    .centerInside()
                    .submit(maxSizePx, maxSizePx);

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!target.get().compress(Bitmap.CompressFormat.JPEG, 85, out)) {
                throw new IOException("Compression failed");
            }
            return out.toByteArray();
        } finally {
            if (target != null) Glide.with(context).clear(target);
        }
    }
}
