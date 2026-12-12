package com.pigeostudios.pwp.warfare.network;

import com.pwp.api.admin.AuditTrail;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.security.StaffPerm;
import com.pwp.coreclient.network.data.AdminAudit;
import net.minecraft.server.level.ServerPlayer;

/**
 * Право и аудит правок редакторов китов, техники и спавнера ({@code Packet*}): раньше они шли мимо журнала
 * {@code logs/pwp-admin-audit.log}. Право — {@link StaffPerm#CONTENT_KITS}; отказ, успех и ошибка пишутся
 * в {@link AdminAudit} (так же, как у {@code AdminAction}).
 */
final class EditorAudit {
    static final StaffPerm PERM = StaffPerm.CONTENT_KITS;

    private EditorAudit() {}

    /** Право на редакторы; без права — запись {@code DENIED} (игрок {@code null} — нет записи, нечего писать). */
    static boolean allowed(ServerPlayer player, String action, String what) {
        if (player == null) return false;
        if (PwpPermissions.has(player, PERM)) return true;
        AdminAudit.record(player, action, what, AuditTrail.Result.DENIED, PERM.id);
        return false;
    }

    /** Право без записи отказа — для открытия редакторов и чтения (не изменяют данные). */
    static boolean canView(ServerPlayer player) {
        return player != null && PwpPermissions.has(player, PERM);
    }

    static void ok(ServerPlayer player, String action, String what) {
        AdminAudit.record(player, action, what, AuditTrail.Result.OK, "");
    }

    static void failed(ServerPlayer player, String action, String what, String error) {
        AdminAudit.record(player, action, what, AuditTrail.Result.FAILED, error);
    }
}
