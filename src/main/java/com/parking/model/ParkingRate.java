package com.parking.model;

import java.math.BigDecimal;

/**
 * Represents configurable parking tariff rates per vehicle category and time block.
 */
public class ParkingRate {

    private long rateId;
    private VehicleType vehicleType;
    private int blockMinutes = 60;
    private BigDecimal firstHourRate = BigDecimal.ZERO;
    private BigDecimal additionalHourRate = BigDecimal.ZERO;

    public ParkingRate() {
    }

    public ParkingRate(VehicleType vehicleType, BigDecimal firstHourRate, BigDecimal additionalHourRate) {
        this(vehicleType, 60, firstHourRate, additionalHourRate);
    }

    public ParkingRate(VehicleType vehicleType, int blockMinutes, BigDecimal firstHourRate, BigDecimal additionalHourRate) {
        this.vehicleType = vehicleType;
        this.blockMinutes = blockMinutes > 0 ? blockMinutes : 60;
        this.firstHourRate = firstHourRate;
        this.additionalHourRate = additionalHourRate;
    }

    public long getRateId() {
        return rateId;
    }

    public void setRateId(long rateId) {
        this.rateId = rateId;
    }

    public VehicleType getVehicleType() {
        return vehicleType;
    }

    public void setVehicleType(VehicleType vehicleType) {
        this.vehicleType = vehicleType;
    }

    public int getBlockMinutes() {
        return blockMinutes;
    }

    public void setBlockMinutes(int blockMinutes) {
        this.blockMinutes = blockMinutes > 0 ? blockMinutes : 60;
    }

    public BigDecimal getFirstHourRate() {
        return firstHourRate;
    }

    public void setFirstHourRate(BigDecimal firstHourRate) {
        this.firstHourRate = firstHourRate;
    }

    public BigDecimal getAdditionalHourRate() {
        return additionalHourRate;
    }

    public void setAdditionalHourRate(BigDecimal additionalHourRate) {
        this.additionalHourRate = additionalHourRate;
    }
}
