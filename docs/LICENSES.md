# Сторонние компоненты и лицензии

Linuxlator распространяется под GPL-3.0-or-later.

## Бинарники в APK

| Компонент | Версия | Лицензия | Источник |
|---|---|---|---|
| proot | 5.1.107.104 (Termux) | GPL-2.0-or-later | https://github.com/termux/proot, пакет Termux |
| proot loader / loader32 | 5.1.107.104 | GPL-2.0-or-later | тот же пакет |
| libtalloc | 2.5.0 | LGPL-3.0-or-later | Samba / Termux |
| libandroid-shmem | 0.7 | Apache-2.0 | https://github.com/termux/libandroid-shmem |

proot распространяется как отдельная программа; исходники доступны по
указанным ссылкам. При публикации APK приложите ссылку на исходники
Termux proot и текст GPL-2.0.

## Библиотеки приложения

| Компонент | Лицензия |
|---|---|
| AndroidX / Jetpack Compose | Apache-2.0 |
| OkHttp | Apache-2.0 |
| kotlinx.serialization / coroutines | Apache-2.0 |
| Apache Commons Compress | Apache-2.0 |
| XZ for Java | 0BSD |
| zstd-jni | BSD-2-Clause |
| Kotlin | Apache-2.0 |

## Образы rootfs

Каждый rootfs содержит собственную лицензионную информацию
(`/usr/share/doc/*/copyright`, `/etc/apk/`, `/var/lib/pacman`).
Debian/Ubuntu/Alpine/Arch — отдельные дистрибутивы; их лицензии не
поглощаются лицензией приложения. При распространении полных образов
сохраняйте их `/usr/share/doc` и тексты лицензий.

## Winlator

Winlator (github.com/brunodev85/winlator) — LGPL-2.1. Код Winlator в этом
MVP не копируется: мы используем только архитектурные идеи (targetSdk 28,
foreground service, выбор GPU) и сторонние библиотеки с совместимыми
лицензиями. Тексты Winlator не включены.
