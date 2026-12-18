package com.pwp.core.model;

import java.util.List;

public class MatchResult {
    public String mapName;
    public String mode;
    public int teamBlueScore;
    public int teamRedScore;
    public String winner;
    public int durationSeconds;
    public String startedAt;
    public String endedAt;
    public List<MatchPlayer> players;
    /**
     * Ключ матча (необязательный): тот же ключ — та же запись, повтор не записывает матч и не начисляет второй раз
     * ({@code match_history.match_key} UNIQUE). Не прислан — берётся заголовок {@code Idempotency-Key}.
     */
    public String matchKey;
}
