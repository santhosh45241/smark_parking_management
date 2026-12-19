package com.parking.service;

import com.parking.dao.TransactionDAO;
import com.parking.model.ParkingRate;
import com.parking.model.ParkingRecord;
import com.parking.model.VehicleType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.Map;

/**
 * Computes parking durations and fees using LocalDateTime, Duration, and BigDecimal.
 * Floating-point arithmetic is intentionally avoided for all financial calculations.
 */
public class ParkingFeeCalculator {

    private static final Map<VehicleType, ParkingRate> DEFAULT_RATES = new EnumMap<>(VehicleType.class);

    static {
        DEFAULT_RATES.put(VehicleType.TWO_WHEELER, new ParkingRate(VehicleType.TWO_WHEELER, new BigDecimal("10.00"), new BigDecimal("5.00")));
        DEFAULT_RATES.put(VehicleType.CAR, new ParkingRate(VehicleType.CAR, new BigDecimal("30.00"), new BigDecimal("20.00")));
        DEFAULT_RATES.put(VehicleType.BUS, new ParkingRate(VehicleType.BUS, new BigDecimal("50.00"), new BigDecimal("30.00")));
        DEFAULT_RATES.put(VehicleType.OTHER, new ParkingRate(VehicleType.OTHER, new BigDecimal("20.00"), new BigDecimal("10.00")));
        DEFAULT_RATES.put(VehicleType.ELECTRIC_VEHICLE, new ParkingRate(VehicleType.ELECTRIC_VEHICLE, new BigDecimal("20.00"), new BigDecimal("10.00")));
    }

    private final TransactionDAO transactionDAO;

    public ParkingFeeCalculator() {
        this(new TransactionDAO());
    }

    public ParkingFeeCalculator(TransactionDAO transactionDAO) {
        this.transactionDAO = transactionDAO;
    }

    /**
     * Calculates non-negative duration in minutes between entry and exit timestamps.
     */
    public long calculateDurationMinutes(LocalDateTime entryTime, LocalDateTime exitTime) {
        if (entryTime == null || exitTime == null) {
            throw new IllegalArgumentException("Entry time and exit time are required.");
        }
        if (exitTime.isBefore(entryTime)) {
            throw new IllegalArgumentException("Exit time cannot be earlier than entry time.");
        }
        return Duration.between(entryTime, exitTime).toMinutes();
    }

    /**
     * Formats minutes as "Xh Ym".
     */
    public static String formatDuration(long totalMinutes) {
        long safe = Math.max(0L, totalMinutes);
        long hours = safe / 60;
        long minutes = safe % 60;
        return hours + "h " + minutes + "m";
    }

    /**
     * Calculates the parking fee using configured database rates (with default fallback).
     */
    public BigDecimal calculateFee(VehicleType vehicleType, LocalDateTime entryTime, LocalDateTime exitTime) {
        ParkingRate rate = resolveRate(vehicleType);
        long minutes = calculateDurationMinutes(entryTime, exitTime);
        return calculateFee(minutes, rate.getBlockMinutes(), rate.getFirstHourRate(), rate.getAdditionalHourRate());
    }

    /**
     * Calculates fee for a specific ParkingRecord from its registration time to exit time,
     * honoring any custom tariff rates and time block saved during registration.
     */
    public BigDecimal calculateFeeForRecord(ParkingRecord record, LocalDateTime exitTime) {
        ParkingRate fallback = resolveRate(record.getVehicleType());
        int blockMins = record.getRateBlockMinutes() > 0 ? record.getRateBlockMinutes() : fallback.getBlockMinutes();
        BigDecimal firstRate = record.getAppliedFirstRate() != null ? record.getAppliedFirstRate() : fallback.getFirstHourRate();
        BigDecimal addRate = record.getAppliedAdditionalRate() != null ? record.getAppliedAdditionalRate() : fallback.getAdditionalHourRate();
        long minutes = calculateDurationMinutes(record.getEntryTime(), exitTime);
        return calculateFee(minutes, blockMins, firstRate, addRate);
    }

    public ParkingRate resolveEffectiveRate(ParkingRecord record) {
        ParkingRate fallback = resolveRate(record.getVehicleType());
        int blockMins = record.getRateBlockMinutes() > 0 ? record.getRateBlockMinutes() : fallback.getBlockMinutes();
        BigDecimal firstRate = record.getAppliedFirstRate() != null ? record.getAppliedFirstRate() : fallback.getFirstHourRate();
        BigDecimal addRate = record.getAppliedAdditionalRate() != null ? record.getAppliedAdditionalRate() : fallback.getAdditionalHourRate();
        return new ParkingRate(record.getVehicleType(), blockMins, firstRate, addRate);
    }

    public BigDecimal calculateFee(long totalMinutes, BigDecimal firstHourRate, BigDecimal additionalHourRate) {
        return calculateFee(totalMinutes, 60, firstHourRate, additionalHourRate);
    }

    /**
     * Pure deterministic fee calculation:
     * - Minimum charge is firstBlockRate.
     * - Partial additional time blocks beyond blockMinutes are rounded upward.
     */
    public BigDecimal calculateFee(long totalMinutes, int blockMinutes, BigDecimal firstBlockRate, BigDecimal additionalBlockRate) {
        if (totalMinutes < 0) {
            throw new IllegalArgumentException("Parking duration cannot be negative.");
        }
        if (blockMinutes <= 0) {
            throw new IllegalArgumentException("Time block minutes must be positive.");
        }
        if (firstBlockRate == null || additionalBlockRate == null
                || firstBlockRate.compareTo(BigDecimal.ZERO) < 0
                || additionalBlockRate.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Tariff rates must be non-negative.");
        }

        BigDecimal total = firstBlockRate;
        if (totalMinutes > blockMinutes) {
            long extraMinutes = totalMinutes - blockMinutes;
            long additionalBlocks = (extraMinutes + blockMinutes - 1) / blockMinutes;
            total = total.add(additionalBlockRate.multiply(BigDecimal.valueOf(additionalBlocks)));
        }
        return total.setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Calculates EV charging energy (simulated 7.2 kW AC charger) and fee in BigDecimal.
     */
    public BigDecimal calculateSimulatedEnergyKwh(long chargingMinutes) {
        if (chargingMinutes <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal hours = BigDecimal.valueOf(chargingMinutes)
                .divide(BigDecimal.valueOf(60), 4, RoundingMode.HALF_UP);
        return hours.multiply(new BigDecimal("7.20")).setScale(2, RoundingMode.HALF_UP);
    }

    public BigDecimal calculateEvChargingFee(long chargingMinutes, BigDecimal hourlyChargingRate) {
        if (chargingMinutes <= 0 || hourlyChargingRate == null || hourlyChargingRate.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        long billableHours = (chargingMinutes + 59) / 60;
        return hourlyChargingRate.multiply(BigDecimal.valueOf(billableHours)).setScale(2, RoundingMode.HALF_UP);
    }

    private ParkingRate resolveRate(VehicleType vehicleType) {
        try {
            return transactionDAO.getRateForType(vehicleType)
                    .orElseGet(() -> DEFAULT_RATES.get(vehicleType));
        } catch (SQLException e) {
            return DEFAULT_RATES.get(vehicleType);
        }
    }
}
