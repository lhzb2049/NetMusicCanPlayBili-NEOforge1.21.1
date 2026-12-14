package com.zhongbai233.net_music_can_play_bili.client.sync;

import com.github.tartaricacid.netmusic.api.lyric.LyricRecord;
import com.zhongbai233.net_music_can_play_bili.client.audio.ClientMediaPreparer;
import com.zhongbai233.net_music_can_play_bili.client.audio.SyncedMediaPlaybackLauncher;
import com.zhongbai233.net_music_can_play_bili.media.sync.PlaybackSessionId;
import com.zhongbai233.net_music_can_play_bili.media.sync.PlaybackSourceId;
import com.zhongbai233.net_music_can_play_bili.util.concurrent.CancellableTaskFuture;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.client.Minecraft;

public final class ClientMediaPrepareLauncher {
   private static final Logger LOGGER = System.getLogger(ClientMediaPrepareLauncher.class.getName());
   private static final ClientMediaPrepareOwnerRegistry SCHEDULED_PREPARES = new ClientMediaPrepareOwnerRegistry();
   private static final ClientMediaPrepareOwnerRegistry SCHEDULED_LYRICS = new ClientMediaPrepareOwnerRegistry();

   private ClientMediaPrepareLauncher() {
   }

   public static void preparePlaybackAsync(ClientMediaSyncPayload payload, UUID sourceId, ClientMediaPreparePolicy policy) {
      if (payload != null && sourceId != null && policy != null) {
         ClientMediaPrepareOwnerRegistry.Key key = keyFor(payload, sourceId);
         if (key != null) {
            ClientMediaPrepareLauncher.PendingPrepare pending = new ClientMediaPrepareLauncher.PendingPrepare();
            if (!SCHEDULED_PREPARES.tryRegister(key, pending)) {
               policy.onPrepareDuplicate(payload, sourceId);
            } else {
               boolean loadLyrics = policy.shouldLoadLyrics(payload, sourceId);
               long started = System.currentTimeMillis();
               policy.onPrepareStarted(payload, sourceId, loadLyrics);
               CancellableTaskFuture<ClientMediaPreparer.PreparedMedia> prepare = ClientMediaPreparer.prepareAudioOnlyAsync(
                  payload.rawUrl(), payload.playUrl(), payload.songName(), policy.allowDolby(payload, sourceId)
               );
               pending.bind(prepare);
               policy.onPrepareScheduled(payload, sourceId);
               prepare.completeOnTimeout(null, Math.max(3L, policy.prepareTimeoutSeconds()), TimeUnit.SECONDS).whenComplete((prepared, error) -> {
                  if (prepared != null && error == null) {
                     policy.onPrepareCompleted(payload, sourceId, prepared, System.currentTimeMillis() - started);
                  } else {
                     prepare.cancelWorker();
                  }

                  SCHEDULED_PREPARES.remove(key, pending);
                  Minecraft client = Minecraft.getInstance();
                  client.execute(() -> finishPrepareOnClient(payload, sourceId, policy, loadLyrics, prepared, error));
               });
            }
         }
      }
   }

   private static void finishPrepareOnClient(
      ClientMediaSyncPayload payload,
      UUID sourceId,
      ClientMediaPreparePolicy policy,
      boolean loadLyrics,
      ClientMediaPreparer.PreparedMedia prepared,
      Throwable error
   ) {
      ClientMediaPlaybackRegistry.ActivePlayback current = ClientMediaPlaybackRegistry.get(sourceId);
      if (current != null && payload.playbackSessionId().equals(current.playbackSessionId())) {
         if (!policy.canHear(sourceId, payload.headphoneRouted())) {
            policy.stop(sourceId);
            policy.onPrepareCancelledCannotHear(payload, sourceId);
         } else {
            if (error != null) {
               policy.onPrepareFailed(payload, sourceId, error);
            } else if (prepared == null) {
               policy.onPrepareTimeout(payload, sourceId);
            }

            long startOffsetMillis = policy.startOffsetMillis(payload, current);
            long totalMillis = policy.totalMillis(payload, current);
            // 源里没有可用音频（例如纯视频本地 MP4，或 B站确认没有音频流）：
            // 不提交声音，但把「媒体已开始」记上，让 MP4/Pad 的视频解码与进度时间轴照常启动。
            if (error == null && prepared != null && prepared.audioPresence() == ClientMediaPreparer.AudioPresence.ABSENT) {
               LOGGER.log(
                  Level.INFO,
                  "客户端确认该媒体没有可用音频，跳过声音提交（画面继续）: source={0} session={1} song={2}",
                  new Object[]{sourceId, payload.sessionId(), payload.songName()}
               );
               ClientMediaPlaybackRegistry.put(sourceId, current.withLyrics(null, "", ""));
               if (loadLyrics) {
                  loadLyricsAsync(keyFor(payload, sourceId), payload, sourceId, policy);
               }
               ClientMediaDemandScheduler.markPlaying(sourceId, payload.sessionId());
               ClientMediaPlayback.markAudioStarted(sourceId, payload.sessionId(), startOffsetMillis, totalMillis);
               return;
            }

            SyncedMediaPlaybackLauncher.LaunchResult launch = SyncedMediaPlaybackLauncher.fromPrepared(
               payload.rawUrl(), payload.songName(), prepared, payload.playUrl(), payload.sessionId(), startOffsetMillis, totalMillis, null, sourceId
            );
            if (launch == null) {
               LOGGER.log(
                  Level.WARNING,
                  "客户端媒体地址无法提交（非 HTTP(S) 且不是可用本地音频），跳过本次播放: source={0} session={1} song={2}",
                  new Object[]{sourceId, payload.sessionId(), payload.songName()}
               );
               ClientMediaDemandScheduler.markLaunchFailed(sourceId, payload.sessionId());
               return;
            }
            ClientMediaPlaybackRegistry.put(sourceId, current.withLyrics(null, "", ""));
            if (loadLyrics) {
               loadLyricsAsync(keyFor(payload, sourceId), payload, sourceId, policy);
            }

            policy.onLaunch(payload, sourceId, startOffsetMillis, launch.playUrl());
            boolean submitted = SyncedMediaPlaybackLauncher.play(
               launch, payload.songName(), (url, lyricRecord) -> policy.createSound(sourceId, payload, url, lyricRecord, startOffsetMillis)
            );
            if (!submitted) {
               ClientMediaDemandScheduler.markLaunchFailed(sourceId, payload.sessionId());
            }
         }
      }
   }

   static void removeScheduledForDevice(UUID sourceId) {
      if (sourceId != null) {
         PlaybackSourceId parsedSourceId = PlaybackSourceId.of(sourceId);
         SCHEDULED_PREPARES.cancelSource(parsedSourceId);
         SCHEDULED_LYRICS.cancelSource(parsedSourceId);
      }
   }

   static void onSessionAccepted(UUID sourceId, PlaybackSessionId sessionId) {
      if (sourceId != null && sessionId != null) {
         removeScheduledForDevice(sourceId);
      }
   }

   static void clearScheduled() {
      SCHEDULED_PREPARES.clear();
      SCHEDULED_LYRICS.clear();
   }

   private static ClientMediaPrepareOwnerRegistry.Key keyFor(ClientMediaSyncPayload payload, UUID sourceId) {
      PlaybackSessionId sessionId = payload.playbackSessionId().orElse(null);
      return sessionId != null ? new ClientMediaPrepareOwnerRegistry.Key(PlaybackSourceId.of(sourceId), sessionId, payload.headphoneRouted()) : null;
   }

   private static void loadLyricsAsync(ClientMediaPrepareOwnerRegistry.Key key, ClientMediaSyncPayload payload, UUID sourceId, ClientMediaPreparePolicy policy) {
      ClientMediaPrepareLauncher.PendingPrepare pending = new ClientMediaPrepareLauncher.PendingPrepare();
      SCHEDULED_LYRICS.replace(key, pending);
      CancellableTaskFuture<LyricRecord> lyric = ClientMediaPreparer.buildLyricAsync(payload.rawUrl(), payload.songName());
      pending.bind(lyric);
      lyric.whenComplete(
         (record, error) -> {
            SCHEDULED_LYRICS.remove(key, pending);
            if (error != null) {
               if (!(error instanceof CancellationException)) {
                  LOGGER.log(
                     Level.DEBUG,
                     "{0} 客户端歌词后台解析失败: source={1} session={2} song=''{3}'' reason={4}",
                     policy.lyricLogLabel(),
                     sourceId,
                     payload.sessionId(),
                     payload.songName(),
                     error.toString()
                  );
               }
            } else {
               if (record != null) {
                  Minecraft.getInstance()
                     .execute(
                        () -> ClientMediaPlaybackRegistry.computeIfPresent(
                           sourceId,
                           (ignored, active) -> payload.playbackSessionId().equals(active.playbackSessionId()) ? active.withLyrics(record, "", "") : active
                        )
                     );
               }
            }
         }
      );
   }

   private static final class PendingPrepare implements ClientMediaPrepareOwnerRegistry.Owner {
      private final AtomicBoolean cancelled = new AtomicBoolean();
      private final AtomicReference<CancellableTaskFuture<?>> task = new AtomicReference<>();

      void bind(CancellableTaskFuture<?> value) {
         if (!this.task.compareAndSet(null, value)) {
            value.cancel(true);
         } else {
            if (this.cancelled.get()) {
               value.cancel(true);
            }
         }
      }

      @Override
      public void cancel() {
         this.cancelled.set(true);
         CancellableTaskFuture<?> value = this.task.get();
         if (value != null) {
            value.cancel(true);
         }
      }
   }
}
