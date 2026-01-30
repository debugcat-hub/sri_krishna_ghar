package com.example.billing_app;

public class Sale {
    private int id;
    private String dateTime;
    private String items;
    private double total;
    private double commission;
    private double netAmount;

    public Sale() {}

    public Sale(int id, String dateTime, String items, double total) {
        this.id = id;
        this.dateTime = dateTime;
        this.items = items;
        this.total = total;
        this.commission = total * 0.20; // 20% commission
        this.netAmount = total - this.commission;
    }

    // Getters and Setters
    public int getId() { return id; }
    public void setId(int id) { this.id = id; }

    public String getDateTime() { return dateTime; }
    public void setDateTime(String dateTime) { this.dateTime = dateTime; }

    public String getItems() { return items; }
    public void setItems(String items) { this.items = items; }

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