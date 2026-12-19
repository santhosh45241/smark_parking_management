package com.parking.model;

import com.parking.model.DomainEnums.SlotType;
import java.util.List;

/**
 * Concrete Vehicle implementation for passenger cars and SUVs.
 */
public class Car extends Vehicle {

    public Car() {
    }

    public Car(String vehicleNumber, String ownerName, String contactNumber) {
        super(vehicleNumber, ownerName, contactNumber);
    }

    @Override
    public VehicleType getVehicleType() {
        return VehicleType.CAR;
    }

    @Override
    public SlotType getPreferredSlotType() {
        return SlotType.CAR;
    }

    @Override
    public List<SlotType> getCompatibleSlotTypes() {
        return List.of(SlotType.CAR, SlotType.VIP);
    }

    @Override
    public boolean requiresChargingPoint() {
        return false;
    }

    @Override
    public String getParkingGuideline() {
        return "Standard Car Bay (CAR slots). VIP bays available on request.";
    }
}
