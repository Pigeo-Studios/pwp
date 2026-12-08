package com.shumai.taczpip.client;

/** Implemented on TaCZ models; no pack IDs or names are required. */
public interface OpticalModel {
    boolean taczpip$hasOpticalLens();
    /** PWP: линза со спецрежимом TaCZ 1.2.0 (тепловизор, ПНВ) — целиком родной рендер и зум TaCZ. */
    boolean taczpip$nativeLens();

    boolean taczpip$isOpticalView(int view);

    default boolean taczpip$nativeHud() {
        return false;
    }
}
