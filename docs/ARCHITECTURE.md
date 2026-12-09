# Архитектура Linuxlator

Документ описывает, как части приложения связаны между собой, где лежат
данные на устройстве и в каком порядке происходит запуск Linux-сессии.
Это MVP: часть решений сознательно упрощена, ограничения перечислены в конце.

## 1. Общая схема

```
┌──────────────────────────── Compose UI ────────────────────────────┐
│ Onboarding · Catalog · ImageDetails · Containers · Settings        │
│ ContainerSettings · Linux (VncSurfaceView) · Crash                 │
└───────────────┬────────────────────────────────────────────────────┘
                │ ViewModel (StateFlow, collectAsStateWithLifecycle)
┌───────────────▼────────────────────────────────────────────────────┐
│ AppGraph — ручной DI-контейнер, живёт в LinuxlatorApp              │
│  catalog · downloads · containers · settings · provisioner         │
│  runtime (один активный контейнер)                                 │
└───────┬───────────────┬───────────────┬───────────────┬────────────┘
        │               │               │               │
   CatalogRepo    DownloadManager   ContainerRepo   ProotRuntime
   (assets/JSON)  DownloadService   (files JSON)    SessionService
        │               │               │               │
   assets/        OkHttp Range      files/containers  Termux proot
   catalog.json   + .part + SHA     <uuid>/            + rootfs
                                        │
                              ImageExtractor (tar.xz/tar.zst)
                                        │
                              Provisioner (первый запуск)
                                        │
                              VNC-клиент ← x11vnc ← Xvfb ← XFCE
                              AudioBridge ← pulse pipe-sink
```

Один экземпляр `AppGraph` создаётся в `LinuxlatorApp.onCreate()` и
передаётся в Compose-навигацию и сервисы через `application as LinuxlatorApp`.
ViewModel-фабрика простая (`SimpleViewModelFactory`), без Hilt/Koin.

## 2. Пакеты

| Пакет | Назначение |
|---|---|
| `dev.linuxlator` | `LinuxlatorApp`, `AppGraph`, `MainActivity` |
| `dev.linuxlator.core` | `AppLog`, `CrashHandler`, `ShareUtils`, каналы уведомлений |
| `dev.linuxlator.data` | `ImageSpec`/`Catalog`, `Container`, репозитории, настройки |
| `dev.linuxlator.download` | `DownloadManager`, `DownloadService`, `ImageExtractor`, `Sha256` |
| `dev.linuxlator.runtime` | `RuntimeAssets`, `ProotCommandBuilder`, `Provisioner`, `ProotRuntime`, `AudioBridge`, `SessionService`, `SetupStatus` |
| `dev.linuxlator.vnc` | `VncClient` (RFB 3.8), `VncSurfaceView`, `VncKeysyms` |
| `dev.linuxlator.ui` | Навигация, экраны, компоненты, тема, ViewModel |
| `dev.linuxlator.ui.error` | `CrashActivity` — экран отчёта о падении |

## 3. Данные

### Каталог

`assets/catalog.json` — встроенный каталог. Схема (`ImageSpec`):

```json
{
  "version": 1,
  "images": [
    {
      "id": "debian-13-arm64",
      "name": "Debian",
      "version": "13 (trixie)",
      "displayName": "Debian 13",
      "arch": "arm64",
      "desktop": "XFCE",
      "format": "tar.xz",
      "url": "https://...",
      "sha256": "…64 hex…",
      "size": 219750512,
      "installedSize": 0,
      "minRamMb": 1024,
      "installProfile": "debian",
      "notes": "…"
    }
  ]
}
```

`CatalogRepository` читает встроенный JSON, затем — если в настройках задан
URL — пытается скачать удалённый каталог (ETag/Last-Modified не используются,
ответ кешируется в памяти). Ошибка удалённого каталога не блокирует работу:
остаётся встроенный. Поле `sha256` обязательно; `size` используется для
прогресса и `Range`-докачки, но фактический размер проверяется по файлу.

### Контейнер

`Container` хранится в `files/containers/<uuid>/container.json`:

```json
{
  "id": "3f2c…",
  "name": "Debian 13",
  "imageId": "debian-13-arm64",
  "imageName": "Debian 13",
  "installProfile": "debian",
  "ramMb": 2048,
  "cpuCores": 2,
  "width": 1280,
  "height": 800,
  "dpi": 120,
  "gpu": "llvmpipe",
  "audioEnabled": true,
  "provisioned": false,
  "createdAt": 1760000000000
}
```

`ContainerRepository` сериализует JSON вручную (org.json), список отдаёт
`StateFlow<List<Container>>`, обновления атомарны на уровне одного процесса.
`provisioned` дублирует наличие маркера
`rootfs/etc/linuxlator/provisioned`; `Provisioner.isProvisioned()` — источник
истины при сомнениях.

### Настройки приложения

`SettingsRepository` — `SharedPreferences`:

- `catalog_url` — переопределение каталога;
- `experimental_gpu` — разрешить Turnip/Zink/VirGL в UI;
- `onboarding_done` — показывать ли вводный экран.

## 4. Файловая раскладка

```
files/
├── runtime/arm64-v8a/        proot, loader, loader32,
│                             libtalloc.so.2, libandroid-shmem.so
│                             (RUNPATH пропатчен на $ORIGIN)
├── runtime/shm/              bind → /dev/shm
├── runtime/resolv.conf       DNS из ConnectivityManager
├── runtime/hosts
├── tmp/                      PROOT_TMP_DIR
├── downloads/                скачанные архивы (…tar.xz / .tar.gz)
├── containers/<uuid>/
│   ├── container.json
│   ├── rootfs/               распакованный дистрибутив
│   └── logs/                 provision.log, session.log
└── logs/app.log              общий лог приложения
```

Имена файлов образов и путь `downloads/` задаются `DownloadManager`.
Частично скачанный файл — `<image>.part`; после SHA-256 он переименовывается,
при несовпадении удаляется.

Termux-сборка proot и библиотек содержит `DT_RUNPATH` на
`/data/data/com.termux/files/usr/lib`, которого в приложении нет. Android
ненадёжно применяет `LD_LIBRARY_PATH` к app data, поэтому в `proot`,
`libtalloc.so.2` и `libandroid-shmem.so` путь заменён на `$ORIGIN`
(скрипт `scripts/patch-runtime-runpath.py`, README рядом с бинарниками).
`RUNTIME_VERSION` в `RuntimeAssets` нужно поднимать при замене бинарников,
чтобы старая распаковка не осталась на устройстве.

## 5. Загрузка и распаковка

1. UI вызывает `DownloadService.start(context, imageId)` (foreground,
   `dataSync`).
2. `DownloadManager` открывает URL с `Range: bytes=<.part size>-`.
   Сервер должен ответить `206`; если ответ `200`, файл перезаписывается.
3. Прогресс публикуется в `StateFlow<Map<String, DownloadState>>`:
   `DOWNLOADING`, `VERIFYING`, `DONE`, `ERROR`. Одновременные запросы на
   один образ сериализуются мьютексом: `DownloadService` и `SessionService`
   не пишут в один `.part` файл.
4. После завершения `Sha256.hash(file)` сравнивается с `ImageSpec.sha256`
   (регистр не важен). При ошибке — удаление и `ERROR` с сообщением.
5. `ImageExtractor` определяет формат по расширению файла:
   - `tar.xz` — `XZCompressorInputStream` + `TarArchiveInputStream`
     (commons-compress);
   - `tar.zst` — `ZstdCompressorInputStream` (zstd-jni) + тот же tar-парсер;
   - `tar.gz` — `GzipCompressorInputStream`.
   Распаковка идёт в `containers/<uuid>/rootfs`; поддерживаются symlink/hardlink.
   Защита от path traversal: записи с `..` или абсолютным путём отклоняются.
6. `SessionService.handleInstall` продолжает установку в том же foreground-
   сервисе: создаёт контейнер, распаковывает, запускает `Provisioner`.
7. Перед загрузкой проверяется свободное место (`StatFs.availableBytes`):
   нужно `installed_size` плюс размер архива, если он ещё не скачан. При
   нехватке установка не начинается; `ENOSPC` во время распаковки также
   превращается в понятное сообщение, а частичный контейнер удаляется.

`DownloadService` и `SessionService` — разные сервисы, но оба foreground.
Установка не стартует сессию автоматически: после `SetupStatus.done`
пользователь сам нажимает «Запустить».

## 6. Первый запуск контейнера (provisioning)

`Provisioner.installScripts()` копирует из assets в rootfs:

- `usr/local/bin/linuxlator-provision` — скрипт профиля (`setup/debian.sh`
  и т.д.);
- `usr/local/bin/linuxlator-start-desktop` — `assets/start-desktop.sh`.

Скрипты запускаются через `proot -0` (fake root) с `HOME=/root`:

```
proot --kill-on-exit --link2symlink -0 -r <rootfs> -w /root \
  -b /dev -b /proc -b /sys \
  -b resolv.conf:/etc/resolv.conf -b hosts:/etc/hosts -b shm:/dev/shm \
  /bin/sh /usr/local/bin/linuxlator-provision
```

Профильные скрипты ставят XFCE, `x11vnc`, `xvfb`, `dbus`, PulseAudio,
браузер, `sudo`, создают пользователя `linuxlator` (uid 1000), записывают
`etc/linuxlator/uid` и маркер `etc/linuxlator/provisioned`. Установка идёт
через пакетный менеджер дистрибутива и требует интернет.

## 7. Запуск сессии

`SessionService.startRuntime()`:

1. `SetupStatus` → `STARTING`.
2. `ProotRuntime.start(container)` в `Dispatchers.IO`:
   - `RuntimeAssets.ensureExtracted()` копирует proot/loader/библиотеки;
   - `ProotCommandBuilder.sessionCommand()` собирает команду:
     ```
     proot --kill-on-exit --link2symlink -i 1000:1000 -r <rootfs> \
       -w /home/linuxlator -b /dev -b /proc -b /sys \
       -b resolv.conf:/etc/resolv.conf -b hosts:/etc/hosts -b shm:/dev/shm \
       /bin/bash -lc 'exec /usr/local/bin/linuxlator-start-desktop'
     ```
   - переменные окружения: `PROOT_TMP_DIR`, `PROOT_LOADER`,
     `LD_LIBRARY_PATH`, `DISPLAY=:0`,
     `PULSE_SERVER=tcp:127.0.0.1:4713`, `LL_WIDTH/LL_HEIGHT/LL_DPI`,
     `LL_RAM_MB`, `LIBGL_ALWAYS_SOFTWARE=1`, `GALLIUM_DRIVER=llvmpipe`.
3. `start-desktop.sh` внутри rootfs:
   - создаёт `/tmp/runtime-linuxlator` и FIFO PulseAudio;
   - поднимает `dbus`, `pulseaudio` с TCP 4713 и `module-pipe-sink`;
   - запускает `Xvfb :0 -screen 0 ${LL_WIDTH}x${LL_HEIGHT}x24 -dpi ${LL_DPI}`;
   - ждёт сокет X11;
   - запускает `x11vnc -display :0 -localhost -nopw -forever -shared -rfbport 5900`;
   - запускает `xfce4-session` (или `startxfce4`) от пользователя `linuxlator`.
4. `ProotRuntime` читает stdout/stderr построчно в `session.log` и
   `StateFlow<SessionState(logLines, phase)>`.
5. Когда x11vnc готов, `VncSurfaceView` подключается к `127.0.0.1:5900`.

`ProotRuntime.stop()` посылает `SIGTERM` процессу proot, ждёт, затем
`destroyForcibly`. `--kill-on-exit` завершает дочерние процессы. При
`SessionService.onDestroy`/`stop()` вызывается `requestStop()`.

CPU-ядра не ограничиваются: без root и NDK нельзя вызвать
`sched_setaffinity`, а системный `/system/bin/taskset` приложение не
использует (запрет на обращения к `/system`). Число ядер передаётся в
окружение как `LL_CPU_CORES` и остаётся рекомендацией.

## 8. VNC

`VncClient` — минимальный клиент RFB 3.8:

- handshake: `RFB 003.008`, security type `None` (x11vnc запущен с `-nopw`
  и слушает только loopback);
- `ClientInit` (shared), `ServerInit` (ширина, высота, pixel format);
- поддерживает сообщения `Raw`, `CopyRect`, `DesktopSize`;
- клиент просит 32bpp ARGB (`bpp=32, depth=24, bigEndian=false, trueColor=true`)
  и складывает пиксели в `Bitmap`, который `VncSurfaceView` рисует на Canvas;
- реконнект с задержкой 1.5–5 с, пока экран открыт и сессия жива.

`VncSurfaceView`:

- `onTouchEvent` → `PointerEvent` (левая кнопка, координаты масштабируются
  из View в framebuffer);
- long-press → правая кнопка; два пальца → колесо;
- IME: `InputConnection` отправляет Unicode keysym (`0x01000000 | codePoint`);
- физическая клавиатура: `KeyEvent` → keysym, модификаторы Ctrl/Alt/Shift
  отправляются отдельными key-down/key-up;
- панель: экранная клавиатура, Ctrl, Alt, Shift, Esc, Tab, Enter,
  Ctrl+Alt+Del.

Ограничения протокола: нет clipboard, нет сжатия (Raw-трафик велик), нет
адаптивного качества. Для локального loopback это приемлемо, но на больших
разрешениях возможны задержки.

## 9. Звук

`start-desktop.sh` добавляет в PulseAudio:

```
load-module module-native-protocol-tcp auth-anonymous=1 listen=127.0.0.1 port=4713
load-module module-pipe-sink file=/tmp/pulse-sink.raw sink_name=android \
  rate=44100 format=s16le channels=2
set-default-sink android
```

`AudioBridge` читает FIFO `/tmp/pulse-sink.raw` (в Android это файл внутри
rootfs, доступный приложению) и пишет PCM в `AudioTrack`
(`USAGE_MEDIA`, stereo, 44100, s16le). Буфер и задержка подбираются
эмпирически; при переполнении старые сэмплы отбрасываются.

## 10. Потоки и жизненный цикл

- Все тяжёлые операции — в `Dispatchers.IO`.
- `ProotRuntime.start()` — `suspend`-функция, завершается вместе с процессом.
- `SessionService` держит `SupervisorJob` + `Dispatchers.IO`, запускает
  `runtime.start()` в `async`, обновляет уведомление и `SetupStatus`.
- `SetupStatus` — глобальный `object` с `StateFlow`; UI читает его на экранах
  деталей образа, контейнеров и Linux.
- Один активный контейнер: повторный `start` останавливает предыдущий.
- `CrashHandler` пишет `files/logs/crash-*.txt` и открывает `CrashActivity`
  (через `PendingIntent`, без `Application`-контекста в UI).

## 11. Безопасность и ограничения

- `targetSdk = 28` — обязательное условие `execve` из `filesDir` без root.
  Не повышать: на `targetSdk >= 29` proot не запустится.
- Приложение не обращается к `/system` на запись и не требует root.
- Сеть: только HTTPS для каталога и образов; VNC/PulseAudio слушают
  `127.0.0.1`.
- `auth-anonymous=1` у PulseAudio допустим только потому, что порт слушает
  loopback; не менять на `0.0.0.0`.
- VNC без пароля также только на loopback; при открытии наружу нужен пароль
  и TLS-туннель.
- SHA-256 проверяется всегда, даже для удалённого каталога. Каталог без
  `sha256` отклоняется.
- proot — не песочница: процессы внутри видят общий `/proc`, `/sys`, сеть
  Android. Не запускайте недоверенные rootfs.
- RAM — мягкий потолок виртуальной памяти процесса (`ulimit -v` плюс 2 ГБ
  запаса), а не лимит всей сессии; CPU не ограничивается (cgroups и
  `sched_setaffinity` без NDK недоступны).
- GPU: только llvmpipe; Turnip/Zink/VirGL — экспериментальные переключатели
  без гарантий, Mali не ускоряется.

## 12. Тестирование

- `app/src/test/.../Sha256Test.kt` — векторы `abc`, пустой файл, регистр,
  прогресс.
- CI: `testDebugUnitTest assembleDebug`, APK в артефактах.
- Ручной чек-лист на устройстве: `docs/DEVICE-TEST.md`.
- Полные образы: `.github/workflows/build-images.yml` (debootstrap + qemu,
  XFCE, x11vnc, PulseAudio, релиз).

## 13. Что дальше (вне MVP)

1. Нативный XServer вместо VNC (интеграция с GL/Surface).
2. Turnip/Zink/VirGL с реальной проверкой на Adreno.
3. Clipboard и сжатие VNC (Tight/ZRLE).
4. Несколько одновременных контейнеров и cgroup-политики (через `su`/shizuku
   там, где доступно).
5. Инкрементальные обновления rootfs.
