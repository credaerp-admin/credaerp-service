package com.saitech.pos.controller;

import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.model.Item;
import com.saitech.pos.util.AppExecutor;
import javafx.animation.PauseTransition;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.util.Duration;
import java.net.URL;
import java.util.List;
import java.util.ResourceBundle;

public class ItemSearchController implements Initializable {

    @FXML private TextField searchField;
    @FXML private TableView<Item> itemTable;
    @FXML private TableColumn<Item, Integer> idCol;
    @FXML private TableColumn<Item, String> nameCol;
    @FXML private TableColumn<Item, String> barcodeCol;
    @FXML private TableColumn<Item, String> genericCol;
    @FXML private TableColumn<Item, Integer> stockCol;
    @FXML private TableColumn<Item, Double> mrpCol;

    private ItemDAO itemDAO = new ItemDAO();
    private ObservableList<Item> itemList = FXCollections.observableArrayList();
    private Item selectedItem;
    private final PauseTransition searchDebounce = new PauseTransition(Duration.millis(250));
    private long loadRequestId = 0;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupTable();
        searchDebounce.setOnFinished(event -> refreshSearchResults());
        loadItemsAsync();

        searchField.textProperty().addListener((obs, oldVal, newVal) -> {
            searchDebounce.playFromStart();
        });

        itemTable.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            selectedItem = newVal;
        });
    }

    private void setupTable() {
        idCol.setCellValueFactory(new PropertyValueFactory<>("id"));
        nameCol.setCellValueFactory(new PropertyValueFactory<>("name"));
        barcodeCol.setCellValueFactory(new PropertyValueFactory<>("barcode"));
        genericCol.setCellValueFactory(new PropertyValueFactory<>("genericName"));
        stockCol.setCellValueFactory(new PropertyValueFactory<>("currentStock"));
        mrpCol.setCellValueFactory(new PropertyValueFactory<>("mrp"));
        mrpCol.setCellFactory(com.saitech.pos.util.UiUtil.twoDecimalNumberCellFactory());
    }

    private void refreshSearchResults() {
        String query = searchField != null && searchField.getText() != null ? searchField.getText().trim() : "";
        if (query.length() >= 2) {
            searchItemsAsync(query);
        } else {
            loadItemsAsync();
        }
    }

    private void loadItemsAsync() {
        final long requestId = ++loadRequestId;
        itemTable.setPlaceholder(new Label("Loading items..."));
        itemTable.setDisable(true);
        javafx.concurrent.Task<List<Item>> loadTask = new javafx.concurrent.Task<>() {
            @Override
            protected List<Item> call() throws Exception {
                return itemDAO.getItemsPaginated(0, 100);
            }
        };

        loadTask.setOnSucceeded(e -> {
            if (requestId != loadRequestId) {
                return;
            }
            List<Item> items = loadTask.getValue();
            itemList.setAll(items);
            itemTable.setItems(itemList);
            itemTable.setDisable(false);
            if (items.isEmpty()) {
                itemTable.setPlaceholder(new Label("No items found."));
            } else {
                itemTable.setPlaceholder(new Label("Type at least 2 characters to search the full catalog."));
            }
        });

        loadTask.setOnFailed(e -> {
            if (requestId != loadRequestId) {
                return;
            }
            itemTable.setDisable(false);
            itemTable.setPlaceholder(new Label("Could not load items."));
        });

        AppExecutor.runTask(loadTask);
    }

    private void searchItemsAsync(String query) {
        final long requestId = ++loadRequestId;
        itemTable.setPlaceholder(new Label("Searching items..."));
        itemTable.setDisable(true);
        javafx.concurrent.Task<List<Item>> searchTask = new javafx.concurrent.Task<>() {
            @Override
            protected List<Item> call() throws Exception {
                return itemDAO.searchItems(query);
            }
        };

        searchTask.setOnSucceeded(e -> {
            if (requestId != loadRequestId) {
                return;
            }
            List<Item> items = searchTask.getValue();
            itemList.setAll(items);
            itemTable.setItems(itemList);
            itemTable.setDisable(false);
            if (items.isEmpty()) {
                itemTable.setPlaceholder(new Label("No matching items found."));
            }
        });

        searchTask.setOnFailed(e -> {
            if (requestId != loadRequestId) {
                return;
            }
            itemTable.setDisable(false);
            itemTable.setPlaceholder(new Label("Could not search items."));
        });

        AppExecutor.runTask(searchTask);
    }

    public Item getSelectedItem() {
        return selectedItem;
    }
}
