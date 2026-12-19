package com.parking.model;

import com.parking.model.DomainEnums.SlotType;
import java.util.List;

/**
 * Concrete Vehicle implementation for two-wheelers (motorcycles, scooters).
 */
public class TwoWheeler extends Vehicle {

    public TwoWheeler() {
    }

    public TwoWheeler(String vehicleNumber, String ownerName, String contactNumber) {
        super(vehicleNumber, ownerName, contactNumber);
    }

    @Override
    public VehicleType getVehicleType() {
        return VehicleType.TWO_WHEELER;
    }

    @Override
    public SlotType getPreferredSlotType() {
        return SlotType.TWO_WHEELER;
    }

    @Override
    public List<SlotType> getCompatibleSlotTypes() {
        return List.of(SlotType.TWO_WHEELER);
    }

    @Override
    public boolean requiresChargingPoint() {
        return false;
    }

    @Override
    public String getParkingGuideline() {
        return "Park in compact Two-Wheeler Zone (TW slots). Helmet lock recommended.";
    }
}
