package com.parking.model;

import com.parking.model.DomainEnums.SlotType;
import java.util.List;

/**
 * Concrete Vehicle implementation for utility, delivery, or unclassified vehicles.
 */
public class OtherVehicle extends Vehicle {

    public OtherVehicle() {
    }

    public OtherVehicle(String vehicleNumber, String ownerName, String contactNumber) {
        super(vehicleNumber, ownerName, contactNumber);
    }

    @Override
    public VehicleType getVehicleType() {
        return VehicleType.OTHER;
    }

    @Override
    public SlotType getPreferredSlotType() {
        return SlotType.CAR;
    }

    @Override
    public List<SlotType> getCompatibleSlotTypes() {
        return List.of(SlotType.CAR, SlotType.BUS, SlotType.VIP);
    }

    @Override
    public boolean requiresChargingPoint() {
        return false;
    }

    @Override
    public String getParkingGuideline() {
        return "Assigned to general Car/Utility bay depending on vehicle dimensions.";
    }
}
