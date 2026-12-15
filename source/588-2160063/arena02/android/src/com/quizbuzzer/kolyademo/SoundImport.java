package com.quizbuzzer.kolyademo;

import android.content.Context;
import android.net.Uri;
import android.media.*;
import java.nio.*;
import java.io.*;

/**
 * Decode on a worker thread, bounded to three seconds of mono 8 kHz unsigned PCM.
 */
public final class SoundImport {

  static final class Converter {

    final ByteArrayOutputStream out = new ByteArrayOutputStream(24000);

    int rate = 44100, channels = 2, encoding = 2;

    long phase;

    float filtered;

    void format(MediaFormat f) {
      rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
      channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
      encoding = f.containsKey(MediaFormat.KEY_PCM_ENCODING) ? f.getInteger(MediaFormat.KEY_PCM_ENCODING) : 2;
      if (rate < 8000 || rate > 192000 || channels < 1 || channels > 8 || (encoding != 2 && encoding != 3 && encoding != 4))
        throw new IllegalArgumentException("Unsupported PCM format");
    }

    void add(ByteBuffer b) {
      b.order(ByteOrder.LITTLE_ENDIAN);
      int width = encoding == 4 ? 4 : encoding == 3 ? 1 : 2;
      while (b.remaining() >= channels * width && out.size() < 24000) {
        float value = 0;
        for (int c = 0; c < channels; c++) value += encoding == 4 ? b.getFloat() : encoding == 3 ? ((b.get() & 255) - 128) / 128f : b.getShort() / 32768f;
        value /= channels;
        filtered += Math.min(1f, 16000f / rate) * (value - filtered);
        phase += 8000;
        while (phase >= rate && out.size() < 24000) {
          phase -= rate;
          out.write(Math.max(0, Math.min(255, 128 + Math.round(filtered * 120))));
        }
      }
    }

    byte[] result() {
      byte[] data = out.toByteArray();
      int fade = Math.min(80, data.length / 2);
      for (int i = 0; i < fade; i++) {
        data[i] = (byte) (128 + ((data[i] & 255) - 128) * i / fade);
        int j = data.length - 1 - i;
        data[j] = (byte) (128 + ((data[j] & 255) - 128) * i / fade);
      }
      return data;
    }
  }

  public static byte[] decode(Context context, Uri uri) throws Exception {
    MediaExtractor extractor = new MediaExtractor();
    MediaCodec codec = null;
    boolean started = false;
    Converter convert = new Converter();
    try {
      extractor.setDataSource(context, uri, null);
      MediaFormat format = null;
      for (int i = 0; i < extractor.getTrackCount(); i++) {
        MediaFormat f = extractor.getTrackFormat(i);
        String mime = f.getString(MediaFormat.KEY_MIME);
        if (mime != null && mime.startsWith("audio/")) {
          extractor.selectTrack(i);
          format = f;
          break;
        }
      }
      if (format == null)
        throw new IOException("У файлі немає звуку");
      String mime = format.getString(MediaFormat.KEY_MIME);
      if ("audio/raw".equals(mime)) {
        convert.format(format);
        ByteBuffer data = ByteBuffer.allocate(65536);
        long deadline=android.os.SystemClock.elapsedRealtime()+15000;
        while (convert.out.size() < 24000) {
          if(Thread.currentThread().isInterrupted()||android.os.SystemClock.elapsedRealtime()>deadline)throw new IOException("Декодування перервано");
          data.clear();
          int n = extractor.readSampleData(data, 0);
          if (n < 0)
            break;
          data.position(0);
          data.limit(n);
          convert.add(data);
          if (!extractor.advance())
            break;
        }
      } else {
        codec = MediaCodec.createDecoderByType(mime);
        codec.configure(format, null, null, 0);
        codec.start();
        started = true;
        boolean inputEnd = false, outputEnd = false;
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        long deadline = android.os.SystemClock.elapsedRealtime() + 15000;
        while (!outputEnd && convert.out.size() < 24000) {
          if (Thread.currentThread().isInterrupted() || android.os.SystemClock.elapsedRealtime() > deadline)
            throw new IOException("Декодування триває надто довго");
          if (!inputEnd) {
            int index = codec.dequeueInputBuffer(10000);
            if (index >= 0) {
              ByteBuffer input = codec.getInputBuffer(index);
              if (input == null)
                throw new IOException("Немає буфера декодера");
              int n = extractor.readSampleData(input, 0);
              if (n < 0) {
                codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                inputEnd = true;
              } else {
                codec.queueInputBuffer(index, 0, n, extractor.getSampleTime(), 0);
                extractor.advance();
              }
            }
          }
          int index = codec.dequeueOutputBuffer(info, 10000);
          if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED)
            convert.format(codec.getOutputFormat());
          else if (index >= 0) {
            if (info.size > 0) {
              convert.format(codec.getOutputFormat());
              ByteBuffer data = codec.getOutputBuffer(index);
              if (data != null) {
                ByteBuffer part = data.duplicate();
                part.position(info.offset);
                part.limit(info.offset + info.size);
                convert.add(part);
              }
            }
            outputEnd = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
            codec.releaseOutputBuffer(index, false);
          }
        }
      }
      byte[] result = convert.result();
      if (result.length == 0)
        throw new IOException("Порожній аудіофайл");
      return result;
    } finally {
      if (codec != null) {
        if (started)
          try {
            codec.stop();
          } catch (Exception ignored) {
          }
        codec.release();
      }
      extractor.release();
    }
  }

  private SoundImport() {
  }
}
