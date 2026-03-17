package com.saitech.pos.controller;

import com.saitech.pos.dao.AnalyticsDAO;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.PieChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.net.URL;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.ResourceBundle;

public class ClinicalController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(ClinicalController.class);

    @FXML private DatePicker startDatePicker;
    @FXML private DatePicker endDatePicker;
    @FXML private BarChart<String, Number> doctorRevenueChart;
    @FXML private PieChart volumePieChart;
    @FXML private TableView<Map<String, Object>> doctorTable;
    @FXML private TableColumn<Map<String, Object>, String> nameColumn;
    @FXML private TableColumn<Map<String, Object>, Integer> visitsColumn;
    @FXML private TableColumn<Map<String, Object>, BigDecimal> revenueColumn;
    @FXML private TableColumn<Map<String, Object>, BigDecimal> apvColumn;

    private AnalyticsDAO analyticsDAO = new AnalyticsDAO();

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        // Default to last 30 days
        startDatePicker.setValue(LocalDate.now().minusDays(30));
        endDatePicker.setValue(LocalDate.now());

        setupTable();
        refreshData();
    }

    private void setupTable() {
        nameColumn.setCellValueFactory(cellData -> 
            new SimpleStringProperty((String) cellData.getValue().get("doctor")));
        visitsColumn.setCellValueFactory(cellData -> 
            new SimpleObjectProperty<>((Integer) cellData.getValue().get("visits")));
        revenueColumn.setCellValueFactory(cellData -> 
            new SimpleObjectProperty<>((BigDecimal) cellData.getValue().get("revenue")));
        apvColumn.setCellValueFactory(cellData -> 
            new SimpleObjectProperty<>((BigDecimal) cellData.getValue().get("apv")));

        // Formatting currency
        revenueColumn.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(BigDecimal item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) setText(null);
                else setText(String.format("Rs. %,.2f", item));
            }
        });
        apvColumn.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(BigDecimal item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) setText(null);
                else setText(String.format("Rs. %,.2f", item));
            }
        });
    }

    @FXML
    private void refreshData() {
        LocalDate start = startDatePicker.getValue();
        LocalDate end = endDatePicker.getValue();
        
        logger.info("Refreshing clinical data from {} to {}", start, end);

        // Calculate days from start date to today for the DAO call
        int days = (int) ChronoUnit.DAYS.between(start, LocalDate.now());
        if (days < 0) days = 0; // Ensure days is not negative

        List<Map<String, Object>> data = analyticsDAO.getDoctorPerformance(days);
        ObservableList<Map<String, Object>> observableData = FXCollections.observableArrayList(data);
        doctorTable.setItems(observableData);

        updateCharts(data);
    }

    private void updateCharts(List<Map<String, Object>> data) {
        // Clear old data
        doctorRevenueChart.getData().clear();
        volumePieChart.getData().clear();

        XYChart.Series<String, Number> series = new XYChart.Series<>();
        series.setName("Revenue by Doctor");

        for (Map<String, Object> entry : data) {
            String doctor = (String) entry.get("doctor");
            BigDecimal revenue = (BigDecimal) entry.get("revenue");
            int visits = (Integer) entry.get("visits");

            // Chart expects Number
            series.getData().add(new XYChart.Data<>(doctor, revenue));
            
            // Pie chart for volume
            volumePieChart.getData().add(new PieChart.Data(doctor + " (" + visits + ")", visits));
        }

        doctorRevenueChart.getData().add(series);
    }

    @FXML
    private void exportToCSV() {
        // Implementation for CSV export can be added here
        logger.info("Exporting clinical data to CSV...");
    }
}
