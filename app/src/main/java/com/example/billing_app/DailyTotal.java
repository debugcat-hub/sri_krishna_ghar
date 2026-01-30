package com.example.billing_app;

public class DailyTotal {
    private String date;
    private double total;
    private double commission;
    private double netAmount;

    public DailyTotal() {}

    // Getters and Setters
    public String getDate() { return date; }
    public void setDate(String date) { this.date = date; }

    public double getTotal() { return total; }
    public void setTotal(double total) {
        this.total = total;
        this.commission = total * 0.20;
        this.netAmount = total - this.commission;
    }

    public double getCommission() { return commission; }
    public void setCommission(double commission) {
        this.commission = commission;
        this.netAmount = this.total - commission;
    }

    public double getNetAmount() { return netAmount; }
    public void setNetAmount(double netAmount) { this.netAmount = netAmount; }
}