package com.pigeostudios.pwp.warfare.match;

/**
 * Конец матча по тикетам. Ничьей в итогах матча нет (победитель — BLUE или RED, так пишут итоги и core), поэтому,
 * если обе команды дошли до нуля одной пачкой списаний между проверками, побеждает та, что ушла в минус меньше (до
 * списания у неё было больше тикетов); поровну — у кого больше точек; и тут поровну — жребий. Раньше в этом случае
 * всегда проигрывали синие.
 */
public final class TicketOutcome {
    private TicketOutcome() {}

    /**
     * Победитель или {@link TicketBleed.Side#NONE} — у обеих команд тикеты есть. {@code *Owned} — точек у команды,
     * {@code coinBlue} — жребий на полное равенство (true — синие).
     */
    public static TicketBleed.Side decide(
            int blueTickets, int redTickets, int blueOwned, int redOwned, boolean coinBlue) {
        boolean blueOut = blueTickets <= 0;
        boolean redOut = redTickets <= 0;
        if (!blueOut && !redOut) return TicketBleed.Side.NONE;
        if (blueOut != redOut) return blueOut ? TicketBleed.Side.RED : TicketBleed.Side.BLUE;
        if (blueTickets != redTickets) return blueTickets > redTickets ? TicketBleed.Side.BLUE : TicketBleed.Side.RED;
        if (blueOwned != redOwned) return blueOwned > redOwned ? TicketBleed.Side.BLUE : TicketBleed.Side.RED;
        return coinBlue ? TicketBleed.Side.BLUE : TicketBleed.Side.RED;
    }
}
