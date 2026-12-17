package com.pwp.coreclient.network;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

public class ClientResponseCache {
    public static volatile JsonArray skinsData = null;
    public static volatile JsonArray factionsData = null;
    public static volatile JsonArray factionVehiclesData = null;
    public static volatile JsonObject factionVehicleDetail = null;
    /** Маркер «core не ответил» в ответе данных (вкладка показывает «нет связи», а не загрузку). */
    public static final String ERROR_KEY = "_pwpError";

    public static volatile JsonObject leaderboardData = null;
    /**
     * Слушатель ответов на админ-действия (PacketAction): получает {@code {action, success, error}}
     * на клиентском потоке. Ставит открытый экран-редактор, снимает при закрытии.
     */
    public static volatile java.util.function.Consumer<JsonObject> actionResultListener = null;

    /**
     * Слушатели ответов по ключу действия ({@code action}): свой слот у каждого действия — экран не перезаписывает
     * чужого слушателя общего {@link #actionResultListener} и не теряет свой ответ. Получают ответ раньше общего.
     */
    private static final java.util.Map<String, java.util.function.Consumer<JsonObject>> ACTION_LISTENERS =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** Поставить (null — снять) слушателя ответа на действие {@code action}. */
    public static void onAction(String action, java.util.function.Consumer<JsonObject> listener) {
        if (action == null) return;
        if (listener == null) ACTION_LISTENERS.remove(action);
        else ACTION_LISTENERS.put(action, listener);
    }

    /** Слушатель действия или null. */
    public static java.util.function.Consumer<JsonObject> actionListener(String action) {
        return action == null ? null : ACTION_LISTENERS.get(action);
    }
}
