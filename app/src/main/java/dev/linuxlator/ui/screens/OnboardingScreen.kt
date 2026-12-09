package dev.linuxlator.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.linuxlator.ui.components.Panel
import dev.linuxlator.ui.theme.Accent
import dev.linuxlator.ui.theme.Background
import dev.linuxlator.ui.theme.Success
import dev.linuxlator.ui.theme.TextSecondary
import dev.linuxlator.ui.theme.Warning

@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Background)
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Spacer(Modifier.height(18.dp))
        Text("🐧", fontSize = 56.sp)
        Text(
            "Linux на Android.\nБез root.",
            style = MaterialTheme.typography.headlineLarge
        )
        Text(
            "Linuxlator запускает ARM64-дистрибутивы в proot-контейнере и показывает " +
                "XFCE-десктоп прямо в приложении.",
            style = MaterialTheme.typography.bodyLarge,
            color = TextSecondary
        )

        Spacer(Modifier.height(6.dp))

        OnboardingCard(
            number = "01",
            title = "Proot, а не виртуализация",
            body = "Образ распаковывается в private storage приложения. Root не нужен, " +
                "ядро Android общее. Это не эмулятор ПК: работают ARM64-программы Linux."
        )
        OnboardingCard(
            number = "02",
            title = "Экран через VNC",
            body = "Внутри контейнера работает Xvfb + x11vnc, приложение подключается " +
                "к 127.0.0.1:5900. Рендеринг программный (llvmpipe), GPU Mali не ускоряется."
        )
        OnboardingCard(
            number = "03",
            title = "Phantom process killer",
            body = "Android 12+ может убивать дочерние процессы приложения. Если сессия " +
                "обрывается, отключите ограничение в «Для разработчиков» или командой " +
                "adb: device_config put activity_manager max_phantom_processes 2147483647.",
            accent = Warning
        )
        OnboardingCard(
            number = "04",
            title = "Первый запуск долгий",
            body = "Базовый rootfs скачивается (4–220 МБ), затем XFCE, x11vnc, браузер " +
                "и PulseAudio ставятся через пакетный менеджер. Это 10–30 минут и 2–4.5 ГБ " +
                "на диске в зависимости от дистрибутива.",
            accent = Success
        )

        Spacer(Modifier.height(10.dp))
        Text(
            "Продолжая, вы принимаете, что это MVP: возможны зависания, звук с задержкой, " +
                "а на устройствах с Mali нет аппаратного GPU-ускорения.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary
        )
        Button(
            onClick = onDone,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text("Принять и продолжить", fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun OnboardingCard(
    number: String,
    title: String,
    body: String,
    accent: Color = Accent
) {
    Panel {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                number,
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.size(width = 26.dp, height = 20.dp)
            )
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(body, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
            }
        }
    }
}
