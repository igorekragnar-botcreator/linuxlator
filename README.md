# Linuxlator

Запуск ARM64 Linux-дистрибутивов на Android без root, в духе Winlator.
MVP: каталог образов, загрузка с докачкой и SHA-256, контейнеры proot,
XFCE-десктоп (X11) в окне приложения.

## Статус MVP

Код написан, компилируется, unit-тесты проходят, debug APK собирается локально.
**На реальном ARM64-устройстве приложение ещё не запускалось**: проверка на
Redmi Pad SE требует ручного прогона по `docs/DEVICE-TEST.md`.

| Функция | Статус |
|---|---|
| Каталог дистрибутивов (Debian 13, Ubuntu 24.04, Arch, Alpine) | код готов |
| Докачка, прогресс, SHA-256, распаковка tar.xz/tar.gz/tar.zst | код готов, SHA-256 покрыт unit-тестами |
| Создание/удаление контейнеров, настройки | код готов |
| proot + rootfs + `start-desktop.sh` | код готов, на устройстве не проверено |
| XFCE через Xvfb + x11vnc, свой VNC-клиент в SurfaceView | код готов (fallback, см. ограничения) |
| Мышь, экранная клавиатура, Ctrl/Alt/Shift/Esc/Tab | код готов; гарантирован ввод ASCII |
| Звук PulseAudio → AudioTrack | код готов, на устройстве не проверено |
| GPU Turnip/Zink/VirGL | не входит в MVP, только llvmpipe |
| Нативный XServer (без VNC) | фаза 2 |
| Проверка на Redmi Pad SE | не выполнялась |

## Требования к сборке

- JDK 17
- Android SDK 35, build-tools 34.0.0 и 35.0.0 (`compileSdk = 35`)
- Android NDK не требуется: proot поставляется prebuilt-бинарником из Termux
  (GPL-2.0-or-later), см. `docs/LICENSES.md`.
- Gradle 8.9

Gradle wrapper в репозитории отсутствует, поэтому локально используется
установленный Gradle 8.9. Основная сборка — GitHub Actions
(`.github/workflows/ci.yml`):

```bash
gradle --no-daemon testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Сборка возможна и без Android Studio; `local.properties` с `sdk.dir` нужен
только для локального запуска.

`targetSdk = 28` — осознанное решение. На Android 10+ при `targetSdk >= 29`
запрещён `execve` файлов из data-каталога приложения. Без этого proot не
запустится без root. Не поднимайте targetSdk.

## Архитектура

```
UI (Compose)
  Onboarding → Catalog → ImageDetails → Containers → ContainerSettings
                                               ↘ Linux (SurfaceView + панель)
Data
  CatalogRepository (assets/catalog.json + remote override)
  ContainerRepository (files/containers/<uuid>/container.json)
  DownloadManager (OkHttp, Range, .part)
  ImageExtractor (commons-compress + xz + zstd-jni)
Runtime
  RootfsProvisioner (первый запуск: apt/pacman/apk + XFCE)
  ProotCommandBuilder / ProotRuntime (Termux proot, link2symlink)
  AudioBridge (PulseAudio pipe-sink → AudioTrack)
VNC
  VncClient (RFB 3.8, Raw/CopyRect/DesktopSize)
  VncSurfaceView (touch → pointer, IME/physical keyboard → keysyms)
```

Подробности: `docs/ARCHITECTURE.md`, карта Winlator и решение о стратегии:
`docs/RECON-WINLATOR.md`.

## Образы

В каталоге — реальные arm64 rootfs:

- Debian 13 (rootfs Linux Containers, arm64, `.tar.xz`)
- Ubuntu 24.04.5 base arm64 (`.tar.gz`)
- Arch Linux ARM aarch64 (`.tar.xz`)
- Alpine 3.20.3 minirootfs (`.tar.gz`)

Это базовые rootfs. XFCE, x11vnc, PulseAudio и браузер ставятся при первом
запуске контейнера (нужен интернет). Скрипты установки — в
`app/src/main/assets/setup/`. Полные образы с предустановленным десктопом
собирает workflow `build-images.yml` и публикует их в Releases; он ещё ни
разу не запускался и требует первого прогона. Каталог поддерживает подмену
URL без обновления APK.

## Ограничения MVP

- **Экран:** X11 работает внутри Xvfb, изображение передаётся по VNC и
  рисуется в SurfaceView. Это разрешённый ТЗ fallback. Нативный XServer
  (как в Winlator) требует интеграции GL-рендерера и вынесен в фазу 2.
- **GPU:** в VNC-режиме используется программный llvmpipe. Turnip/Zink/VirGL
  в настройках присутствуют как экспериментальные и не обещают ускорения.
  На Mali аппаратного ускорения нет.
- **RAM/CPU:** proot не создаёт cgroup. RAM задаёт мягкий потолок виртуальной
  памяти процесса (`ulimit -v`, с запасом 2 ГБ) и не ограничивает сессию
  целиком; число CPU-ядер передаётся как рекомендация. Это не изоляция.
- **Звук:** PulseAudio пишет PCM в FIFO, приложение играет через AudioTrack.
  Задержка выше, чем у нативного аудио; возможны щелчки.
- **Первый запуск:** установка XFCE занимает 10–30 минут и 2–4.5 ГБ на диске
  в зависимости от дистрибутива. Нужен интернет и свободное место.
- **Клавиатура:** латиница и ASCII работают через keysyms. Кириллица зависит
  от раскладки внутри гостя: Xvfb стартует с US-раскладкой, поэтому ввод
  не-ASCII символов не гарантируется.
- **Phantom process killer:** Android 12+ может убивать дочерние процессы.
  Инструкция по отключению — на онбординге и в настройках.
- **Устройство:** полная проверка на Redmi Pad SE не выполнялась. На
  x86_64-эмуляторе (Android 16) проверены все экраны, загрузка, SHA-256 и
  распаковка; proot там запускается, но гость зависает в `tracing stop` —
  ARM-трансляция не поддерживает ptrace-сценарий proot. Это ограничение
  эмулятора, но реальный ARM64-запуск всё ещё нужно проверить.

## Лицензии

Код приложения — GPL-3.0-or-later. proot — GPL-2.0-or-later (Termux).
Список и тексты: `docs/LICENSES.md`, `LICENSE`, `NOTICE`.
