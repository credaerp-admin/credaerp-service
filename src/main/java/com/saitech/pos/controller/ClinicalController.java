package com.saitech.pos.controller;

import com.saitech.pos.dao.AnalyticsDAO;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.UiUtil;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.PieChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.stage.FileChooser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.net.URL;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.ResourceBundle;

public class ClinicalController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(ClinicalController.class);

    @FXML private DatePicker startDatePicker;
    @FXML private DatePicker endDatePicker;
    @FXML private Button refreshBtn;
    @FXML private Button exportBtn;
    @FXML private BarChart<String, Number> doctorRevenueChart;
    @FXML private PieChart volumePieChart;
    @FXML private TableView<Map<String, Object>> doctorTable;
    @FXML private TableColumn<Map<String, Object>, String> nameColumn;
    @FXML private TableColumn<Map<String, Object>, Integer> visitsColumn;
    @FXML private TableColumn<Map<String, Object>, BigDecimal> revenueColumn;
    @FXML private TableColumn<Map<String, Object>, BigDecimal> apvColumn;

    private AnalyticsDAO analyticsDAO = new AnalyticsDAO();
    private final ObservableList<Map<String, Object>> doctorData = FXCollections.observableArrayList();

    @FXML private javafx.scene.layout.VBox rootPane;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        if (!com.saitech.pos.util.AuthorizationService.requirePermission(com.saitech.pos.util.Permission.CLINICAL_DATA, rootPane)) return;
        // Default to last 30 days
        startDatePicker.setValue(LocalDate.now().minusDays(30));
        endDatePicker.setValue(LocalDate.now());

        setupTable();
        doctorTable.setItems(doctorData);
        refreshData();
    }

    private void setupTable() {
        nameColumn.setCellValueFactory(cellData -> 
            new SimpleStringProperty((String) cellData.getValue().get("doctor")));
        visitsColumn.setCellValueFactory(cellData -> 
            new SimpleObjectProperty<>((Integer) cellData.getValue().get("visits")));
        revenueColumn.setCellValueFactory(cellData -> 
            new SimpleObjectProperty<>((BigDecimal) cellData.getValue().get("total_net")));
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
        String validationMessage = validateDateRange(start, end);
        if (validationMessage != null) {
            showAlert(Alert.AlertType.WARNING, "Invalid Date Range", validationMessage);
            return;
        }

        logger.info("Refreshing clinical data from {} to {}", start, end);
        doctorTable.setPlaceholder(new Label("Loading clinical analytics..."));
        setUiBusy(true);

        javafx.concurrent.Task<List<Map<String, Object>>> loadTask = new javafx.concurrent.Task<>() {
            @Override
            protected List<Map<String, Object>> call() {
                return analyticsDAO.getDoctorPerformance(start, end);
            }

            @Override
            protected void succeeded() {
                doctorData.setAll(getValue());
                updateCharts(doctorData);
                if (doctorData.isEmpty()) {
                    doctorTable.setPlaceholder(new Label("No doctor analytics found for the selected period."));
                }
                setUiBusy(false);
            }

            @Override
            protected void failed() {
                logger.error("Error refreshing clinical analytics", getException());
                doctorData.clear();
                updateCharts(doctorData);
                doctorTable.setPlaceholder(new Label("Unable to load clinical analytics."));
                setUiBusy(false);
                showAlert(Alert.AlertType.ERROR, "Load Error", "Failed to load clinical analytics.");
            }
        };

        AppExecutor.runTask(loadTask);
    }

    private void updateCharts(List<Map<String, Object>> data) {
        // Clear old data
        doctorRevenueChart.getData().clear();
        volumePieChart.getData().clear();

        XYChart.Series<String, Number> series = new XYChart.Series<>();
        series.setName("Revenue by Doctor");

        for (Map<String, Object> entry : data) {
            String doctor = (String) entry.get("doctor");
            if (doctor == null) doctor = "Unknown";

            BigDecimal revenue = (BigDecimal) entry.get("total_net");
            if (revenue == null) revenue = BigDecimal.ZERO;

            Integer visits = (Integer) entry.get("visits");
            if (visits == null) visits = 0;

            // Chart expects Number
            series.getData().add(new XYChart.Data<>(doctor, revenue));
            
            // Pie chart for volume
            volumePieChart.getData().add(new PieChart.Data(doctor + " (" + visits + ")", visits));
        }

        doctorRevenueChart.getData().add(series);

        // Install tooltips for interactivity
        UiUtil.installChartTooltips(doctorRevenueChart);
        UiUtil.installChartTooltips(volumePieChart);
    }

    @FXML
    private void exportToCSV() {
        if (doctorData.isEmpty()) {
            showAlert(Alert.AlertType.INFORMATION, "No Data", "There is no clinical analytics data to export.");
            return;
        }

        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Export Clinical Analytics");
        fileChooser.setInitialFileName("clinical_analytics.csv");
        fileChooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files", "*.csv"));

        File file = fileChooser.showSaveDialog(doctorTable.getScene().getWindow());
        if (file == null) {
            return;
        }

        try (PrintWriter writer = new PrintWriter(file)) {
            writer.println("Doctor Name,Total Prescriptions,Total Revenue,Average Prescription Value");
            for (Map<String, Object> row : doctorData) {
                Number visits = (Number) row.get("visits");
                BigDecimal revenue = (BigDecimal) row.get("revenue");
                BigDecimal apv = (BigDecimal) row.get("apv");
                
                writer.printf("\"%s\",%d,%.2f,%.2f%n",
                        escapeCsv(String.valueOf(row.get("doctor"))),
                        visits != null ? visits.intValue() : 0,
                        revenue != null ? revenue.doubleValue() : 0.0,
                        apv != null ? apv.doubleValue() : 0.0);
            }
            showAlert(Alert.AlertType.INFORMATION, "Export Complete", "Clinical analytics exported to " + file.getName() + ".");
        } catch (Exception e) {
            logger.error("Failed to export clinical analytics", e);
            showAlert(Alert.AlertType.ERROR, "Export Failed", "Unable to export clinical analytics.");
        }
    }

    private void setUiBusy(boolean busy) {
        if (refreshBtn != null) {
            refreshBtn.setDisable(busy);
        }
        if (exportBtn != null) {
            exportBtn.setDisable(busy || doctorData.isEmpty());
        }
        if (doctorTable != null) {
            doctorTable.setDisable(busy);
        }
    }

    private void showAlert(Alert.AlertType type, String title, String content) {
        Alert alert = new Alert(type);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(content);
        alert.showAndWait();
    }

    private String escapeCsv(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\"", "\"\"");
    }

    static String validateDateRange(LocalDate start, LocalDate end) {
        if (start == null || end == null) {
            return "Please select both start and end dates.";
        }
        if (start.isAfter(end)) {
            return "Start date cannot be after end date.";
        }
        return null;
    }
}
