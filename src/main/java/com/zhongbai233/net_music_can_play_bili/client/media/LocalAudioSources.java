package com.zhongbai233.net_music_can_play_bili.client.media;

import com.github.tartaricacid.netmusic.api.lyric.LyricRecord;
import com.github.tartaricacid.netmusic.client.audio.MusicPlayManager;
import java.net.URL;
import java.nio.file.Path;
import java.util.function.BiFunction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;

/**
 * 本地音频入口：把 NetMusic 唱片里写的 {@code file:} 地址或盘符绝对路径，变成
 * <strong>去掉同步参数、可直接交给 NetMusic 原生 {@code LocalFileHandler}</strong> 的 file URL。
 *
 * <p>为什么需要它：本移植的同步播放器（MP4 物品 / Pad / 现代唱片机）在提交声音前有一道
 * {@code PlayableMediaUrl.isHttp} 闸门，非 http(s) 的 {@code file:} 地址会被拒绝，
 * 于是本地 mp3 / flac / aac / m4a 音频在 MP4 队列里「只有进度没有声音」。
 * 白名单、大小上限与真实路径校验沿用 {@link MediaSourceClassifier} / {@link LocalMediaPolicy}。
 *
 * <p>纯逻辑入口 {@link #resolveFor(String, String)} 不依赖 Minecraft 类，可离线验证。
 */
public final class LocalAudioSources {
   private LocalAudioSources() {
   }

   /**
    * @param handled  false 表示不是本地音频（交回原有 http(s) 通路）；true 表示已按本地音频处理
    * @param playable 白名单校验通过，{@code url} 可直接提交给 NetMusic
    * @param url      去掉同步参数的 {@code file:} URL（仅 playable 时非空）
    * @param reason   判定原因，直接进日志
    */
   public record Resolution(boolean handled, boolean playable, String url, String reason) {
   }

   /** 纯逻辑入口（离线验证直接调它）：只认「白名单允许的本地音频」。 */
   public static Resolution resolveFor(String rawUrl, String gameDirectory) {
      if (rawUrl == null || rawUrl.isBlank()) {
         return new Resolution(false, false, null, "空地址");
      }

      MediaSourceClassifier.Classification classification = MediaSourceClassifier.classify(rawUrl, gameDirectory);
      if (classification.kind() != SourceKind.LOCAL_AUDIO) {
         return new Resolution(false, false, null, classification.reason());
      }

      if (!classification.allowed() || classification.path() == null) {
         return new Resolution(true, false, null, classification.reason());
      }

      try {
         // toASCIIString：空格与中文都按 UTF-8 百分号编码，交给 NetMusic / java.net.URI 更稳。
         String url = Path.of(classification.path()).toUri().toASCIIString();
         return new Resolution(true, true, url, classification.reason());
      } catch (RuntimeException error) {
         return new Resolution(true, false, null, "本地音频路径无法转换为 file URL: " + error);
      }
   }

   /** 客户端入口（需要游戏目录来跑白名单校验）。 */
   public static Resolution resolveClient(String rawUrl) {
      Minecraft minecraft = Minecraft.getInstance();
      if (minecraft == null || minecraft.gameDirectory == null) {
         return new Resolution(false, false, null, "客户端还没准备好（游戏目录未知）");
      }

      return resolveFor(rawUrl, minecraft.gameDirectory.getAbsolutePath());
   }

   /**
    * 把干净的 file URL 交给 NetMusic 的 {@link MusicPlayManager} —— 它会走 {@code LocalFileHandler}，
    * 与 NetMusic 原生的本地音频播放完全同一条通路。异常交给调用方记日志。
    */
   public static void playFile(
      String url, String songName, LyricRecord lyricRecord, BiFunction<URL, LyricRecord, SoundInstance> soundFactory
   ) {
      MusicPlayManager.play(url, songName, fileUrl -> soundFactory.apply(fileUrl, lyricRecord));
   }
}
