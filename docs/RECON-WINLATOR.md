# Разведка Winlator 11.2 и выбор стратегии

## Что проверено

- Тег `v11.2.0` основного репозитория `brunodev85/winlator`.
- `git ls-tree` сабмодуля `winlator-app` (коммит `c2f4ad4`).
- `app/build.gradle`: `minSdk 26`, `targetSdk 28`, `compileSdk 35`,
  `ndkVersion 24.0.8215888`, CMake 3.22.1.
- `AndroidManifest.xml`: foreground service `mediaPlayback`, XServer activity.
- Java-пакет `com.winlator.xserver`: ~100 файлов, X11-протокол на Java.
- Ассеты: `box64-0.4.4.tzst`, `dxvk-2.4.1.tzst`, `wine` (rootfs.tzst),
  `turnip-26.2.0.tzst`, `virgl-23.1.9.tzst`, `vortek-2.1.tzst` и т.д.

## Карта модулей Winlator

```
winlator/                    мета-репозиторий
  app -> winlator-app        исходники Android-приложения
  gladio -> brunodev85/gladio   загрузчик/совместимость glibc
  vortek -> brunodev85/vortek   GL/Vulkan-мост
  android_alsa/              ALSA для Android
  glibc_patches/             патчи glibc
  installable_components/    Wine-компоненты
  wine_addons/               Wine-аддоны

winlator-app/app/src/main/
  java/com/winlator/xserver/ Java XServer, extensions, WindowManager
  java/com/winlator/container/ Container, GraphicsDrivers, DXWrapperPicker
  java/com/winlator/widget/XServerView.java  GLSurfaceView + ввод
  cpp/gladiorenderer/        GLES-рендерер X11
  cpp/vortekrenderer/        Vulkan/GL мост
  cpp/libadrenotools/        Turnip
  cpp/winlator/              JNI, xconnector, drawable, gpu_image
  assets/                    Wine, Box64, DXVK, rootfs, GPU-драйверы
```

## Почему не форк

1. **В 11.2 нет proot.** В дереве `winlator-app` нет `app/src/main/cpp/proot`;
   поиск по `proot/PRoot` не находит ничего, кроме `PreloaderDialog`.
   Вместо него — `gladio`/`vortek` и Wine-специфичный запуск. Задание
   предполагает старую структуру Winlator, но в актуальном теге её нет.
2. **XServer не является отдельной библиотекой.** `XServer` принимает
   `XServerDisplayActivity`, тянет `GLRenderer`, `WinHandler`,
   `XServerView`, `XInputExtension`, `DRI3`, `Present`, `SHM`. Это не
   «подключить AAR», это переписывание половины приложения.
3. **Объём и сборка.** Основной репозиторий — 323 МБ, приложение —
   отдельный сабмодуль, ассеты Wine/DXVK/Box64 надо удалять вместе с
   десятками классов. NDK в проекте — 24.0.8215888, CMake-граф завязан на
   gladio/vortek. За один рабочий день с нуля это не собрать и не
   проверить.
4. **Цель MVP — Linux, а не Windows.** Проще выкинуть весь Wine-слой,
   чем вычищать его из Winlator.

## Выбранная стратегия B

Новое приложение на:

- **Termux proot 5.1.107.104** (prebuilt aarch64) + loader + libtalloc +
  libandroid-shmem. `--link2symlink`, `--kill-on-exit`, `-0` для
  provisioning, `-i uid:gid` для десктопа.
- **X11 через Xvfb + x11vnc** внутри rootfs; собственный VNC-клиент RFB 3.8
  в SurfaceView. Это разрешённый ТЗ fallback; нативный XServer — фаза 2.
- **llvmpipe** для программного GL. Turnip/Zink/VirGL оставлены в модели
  настроек как экспериментальные, без обещаний.
- **PulseAudio** TCP 4713 + `module-pipe-sink` → FIFO → AudioTrack.
- **Compose UI** с экранами из ТЗ.

## Что переиспользовано легально

- Идея targetSdk 28 и foreground service — архитектурная, не код.
- Библиотеки: commons-compress, xz, zstd-jni (те же, что в Winlator, но
  это независимые Apache/BSD-проекты).
- proot — Termux, GPL-2.0-or-later; исходники и копирайты сохранены.
