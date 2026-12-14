package com.zhongbai233.net_music_can_play_bili.client.gui;

/**
 * MP4 离屏 GUI 的浮层布局（竖屏 256x448 / 横屏 448x256）。
 *
 * <p>{@code MP4OffscreenGuiRenderer} 负责画、{@code MP4FocusScreen} 负责点 —— 两边必须用同一套矩形，
 * 否则会出现「看得到点不到 / 点到了别的东西」。竖屏的字幕设置与画质菜单统一放在视频区
 * （30,58,196,184）内部：这里不与标题、进度、播放键、音量、底部按钮的文字重叠，
 * 配合不透明底色（{@link #PANEL_BG}）彻底消除截图里的「菜单文字叠在控件文字上」。
 *
 * <p>纯常量与矩形运算，不依赖 Minecraft 类，可离线验证。
 */
public final class MP4OffscreenMenuLayout {
   public static final int PORTRAIT_WIDTH = 256;
   public static final int PORTRAIT_HEIGHT = 448;
   public static final int LANDSCAPE_WIDTH = 448;
   public static final int LANDSCAPE_HEIGHT = 256;

   /** 菜单 / 队列面板统一的不透明底色（0xFF10141E）：上层文字不会透出下层文字。 */
   public static final int PANEL_BG = 0xFF10141E;
   /** 登录浮层的遮罩色（0xFF05070C，不透明）：登录二维码是模态页，下面不残留可读文字。 */
   public static final int LOGIN_SCRIM_BG = 0xFF05070C;

   public static final Rect PORTRAIT_VIDEO_AREA = new Rect(30, 58, 196, 184);
   public static final Rect PORTRAIT_PLAYLIST = new Rect(18, 62, 220, 242);
   public static final Rect PORTRAIT_SUBTITLE_MENU = new Rect(80, 91, 96, 118);
   public static final Rect PORTRAIT_QUALITY_MENU = new Rect(85, 84, 86, 132);

   public static final Rect LANDSCAPE_PLAYLIST = new Rect(72, 44, 304, 76);
   public static final Rect LANDSCAPE_SUBTITLE_MENU = new Rect(232, 48, 108, 114);
   public static final Rect LANDSCAPE_QUALITY_MENU = new Rect(318, 42, 94, 132);

   private MP4OffscreenMenuLayout() {
   }

   /** 竖屏「字幕设置」四个选项（关 / 主 / 副 / AI字幕）的点击与绘制矩形；index 越界钳到 0..3。 */
   public static Rect portraitSubtitleOption(int index) {
      int safe = Math.max(0, Math.min(3, index));
      int y = PORTRAIT_SUBTITLE_MENU.y() + 32 + safe * 21;
      int w = safe == 3 ? 72 : 44;
      return new Rect(PORTRAIT_SUBTITLE_MENU.x() + 14, y, w, 14);
   }

   /** 竖屏「画质」八个选项的点击与绘制矩形；index 越界钳到 0..7。 */
   public static Rect portraitQualityOption(int index) {
      int safe = Math.max(0, Math.min(7, index));
      return new Rect(PORTRAIT_QUALITY_MENU.x() + 10, PORTRAIT_QUALITY_MENU.y() + 22 + safe * 13, 66, 11);
   }

   public record Rect(int x, int y, int w, int h) {
      public int right() {
         return this.x + this.w;
      }

      public int bottom() {
         return this.y + this.h;
      }

      public boolean contains(int px, int py) {
         return px >= this.x && px < this.right() && py >= this.y && py < this.bottom();
      }

      public boolean inside(Rect outer) {
         return this.x >= outer.x() && this.y >= outer.y() && this.right() <= outer.right() && this.bottom() <= outer.bottom();
      }

      public boolean intersects(Rect other) {
         return this.x < other.right() && other.x() < this.right() && this.y < other.bottom() && other.y() < this.bottom();
      }
   }
}
