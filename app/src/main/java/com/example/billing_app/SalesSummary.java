package com.example.billing_app;

import java.util.ArrayList;

public class SalesSummary {
    private ArrayList<Sale> salesList;
    private double totalAmount;
    private double totalCommission;
    private double netAmount;

    public SalesSummary() {
        salesList = new ArrayList<>();
    }

    // Getters and Setters
    public ArrayList<Sale> getSalesList() { return salesList; }
    public void setSalesList(ArrayList<Sale> salesList) { this.salesList = salesList; }

    public double getTotalAmount() { return totalAmount; }
    public void setTotalAmount(double totalAmount) {
        this.totalAmount = totalAmount;
        this.totalCommission = totalAmount * 0.20;
        this.netAmount = totalAmount - this.totalCommission;
    }

    public double getTotalCommission() { return totalCommission; }
    public void setTotalCommission(double totalCommission) {
        this.totalCommission = totalCommission;
        this.netAmount = this.totalAmount - totalCommission;
    }

    public double getNetAmount() { return netAmount; }
    public void setNetAmount(double netAmount) { this.netAmount = netAmount; }
}