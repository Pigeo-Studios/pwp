package com.pwp.coreclient.mixin;

import io.netty.channel.Channel;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Гонка входа Forge 1.20.1 — «Превышено время ожидания» при переходе лобби ↔ матч (30.11 и 05.12.2026): сокет
 * переставал читаться, сервер получал приветствие, а клиент — ни одного байта до таймаута.
 *
 * <p>{@code setProtocol} включает чтение отложенно ({@code eventLoop().execute(setAutoRead(true))}), а
 * {@code sendPacket} при смене протокола выключает его сразу из своего потока («Server Connector»), и netty снимает
 * интерес к чтению ещё одной задачей. Если отложенное включение из {@code channelActive} выполняется между ними, флаг
 * {@code autoRead} уже true, поэтому следующее {@code setAutoRead(true)} не вызывает {@code read()} — интерес к
 * чтению так и не возвращается. Поэтому после каждого {@code setProtocol} читаем явно: задача встаёт в очередь
 * сетевого потока позже снятия интереса. Соединению, которому чтение выключили нарочно ({@code setReadOnly}), его не
 * возвращаем. Увеличение таймаутов ({@link ConnectionTimeoutMixin}) от этой гонки не помогает.
 */
@Mixin(Connection.class)
public abstract class ConnectionReadResumeMixin {
    @Inject(method = "setProtocol", at = @At("TAIL"))
    private void pwp$resumeRead(ConnectionProtocol protocol, CallbackInfo ci) {
        Channel channel = ((Connection) (Object) this).channel();
        channel.eventLoop().execute(() -> {
            if (channel.isOpen() && channel.config().isAutoRead()) channel.read();
        });
    }
}
