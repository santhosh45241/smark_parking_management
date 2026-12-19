package com.parking.model;

import com.parking.model.DomainEnums.SlotType;
import java.util.List;

/**
 * Concrete Vehicle implementation for buses and heavy commercial coaches.
 */
public class Bus extends Vehicle {

    public Bus() {
    }

    public Bus(String vehicleNumber, String ownerName, String contactNumber) {
        super(vehicleNumber, ownerName, contactNumber);
    }

    @Override
    public VehicleType getVehicleType() {
        return VehicleType.BUS;
    }

    @Override
    public SlotType getPreferredSlotType() {
        return SlotType.BUS;
    }

    @Override
    public List<SlotType> getCompatibleSlotTypes() {
        return List.of(SlotType.BUS);
    }

    @Override
    public boolean requiresChargingPoint() {
        return false;
    }

    @Override
    public String getParkingGuideline() {
        return "Oversized Heavy Vehicle Zone (BUS slots). Maintain 2m clearance.";
    }
}
