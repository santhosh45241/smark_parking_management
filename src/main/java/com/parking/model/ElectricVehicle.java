package com.parking.model;

import com.parking.model.DomainEnums.SlotType;
import java.util.List;

/**
 * Concrete Vehicle implementation for electric vehicles requiring EV charging infrastructure.
 */
public class ElectricVehicle extends Vehicle {

    public ElectricVehicle() {
    }

    public ElectricVehicle(String vehicleNumber, String ownerName, String contactNumber) {
        super(vehicleNumber, ownerName, contactNumber);
    }

    @Override
    public VehicleType getVehicleType() {
        return VehicleType.ELECTRIC_VEHICLE;
    }

    @Override
    public SlotType getPreferredSlotType() {
        return SlotType.EV;
    }

    @Override
    public List<SlotType> getCompatibleSlotTypes() {
        return List.of(SlotType.EV);
    }

    @Override
    public boolean requiresChargingPoint() {
        return true;
    }

    @Override
    public String getParkingGuideline() {
        return "Dedicated EV Charging Bay (EV slots). Software-monitored charging session initialized.";
    }
}
