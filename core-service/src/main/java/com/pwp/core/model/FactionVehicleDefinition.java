package com.pwp.core.model;

public class FactionVehicleDefinition {
    public String faction;
    public String vehicleName;
    public String displayName;
    public String vehicleId;
    public float yaw;
    public int respawnTime = 60;
    public int initialTime = 60;
    public String category = "";
    /** SkinId скина SBW/FCP ("" — скин машины по умолчанию). null в PUT — оставить прежний (редактор в игре). */
    public String skin;
    public String inventory;
}
