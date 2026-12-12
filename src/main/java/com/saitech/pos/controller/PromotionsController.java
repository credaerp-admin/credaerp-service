package com.saitech.pos.controller;

import com.saitech.pos.dao.PromotionDAO;
import com.saitech.pos.model.PromotionOffer;
import com.saitech.pos.service.PromotionEngine;
import com.saitech.pos.util.AlertUtil;
import com.saitech.pos.util.AuthorizationService;
import com.saitech.pos.util.Permission;
import com.saitech.pos.util.UiUtil;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URL;
import java.time.LocalDate;
import java.util.List;
import java.util.ResourceBundle;

public class PromotionsController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(PromotionsController.class);

    @FXML private VBox rootPane;
    @FXML private TableView<PromotionOffer> offersTable;
    @FXML private TableColumn<PromotionOffer, String> nameCol;
    @FXML private TableColumn<PromotionOffer, String> typeCol;
    @FXML private TableColumn<PromotionOffer, String> ruleCol;
    @FXML private TableColumn<PromotionOffer, String> scopeCol;
    @FXML private TableColumn<PromotionOffer, String> targetsCol;
    @FXML private TableColumn<PromotionOffer, String> validityCol;
    @FXML private TableColumn<PromotionOffer, String> statusCol;
    @FXML private TableColumn<PromotionOffer, Void> actionCol;

    private final PromotionDAO promotionDAO = new PromotionDAO();

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        if (!AuthorizationService.requirePermission(Permission.PROMOTIONS_MANAGE, rootPane)) {
            return;
        }
        setupColumns();
        loadOffers();
    }

    private void setupColumns() {
        nameCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().getName()));
        typeCol.setCellValueFactory(data -> new SimpleStringProperty(
                data.getValue().getOfferType() != null ? data.getValue().getOfferType().getDisplayName() : ""));
        ruleCol.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().getRuleSummary()));
        scopeCol.setCellValueFactory(data -> new SimpleStringProperty(
                data.getValue().getAppliesTo() != null ? data.getValue().getAppliesTo().getDisplayName() : ""));
        targetsCol.setCellValueFactory(data -> {
            String names = data.getValue().getTargetDisplayNames();
            return new SimpleStringProperty(names != null && !names.isBlank() ? names : "-");
        });

        validityCol.setCellValueFactory(data -> {
            PromotionOffer o = data.getValue();
            String start = o.getStartDate() != null ? o.getStartDate().toString() : "Anytime";
            String end = o.getEndDate() != null ? o.getEndDate().toString() : "Ongoing";
            String base = start + " to " + end;
            if (o.getStartTime() != null && o.getEndTime() != null) {
                base += " (" + o.getStartTime() + "-" + o.getEndTime() + ")";
            }
            return new SimpleStringProperty(base);
        });

        statusCol.setCellValueFactory(data -> {
            PromotionOffer o = data.getValue();
            if (!o.isActive()) return new SimpleStringProperty("DISABLED");
            LocalDate today = LocalDate.now();
            if (o.getStartDate() != null && today.isBefore(o.getStartDate())) return new SimpleStringProperty("UPCOMING");
            if (o.getEndDate() != null && today.isAfter(o.getEndDate())) return new SimpleStringProperty("EXPIRED");
            return new SimpleStringProperty("ACTIVE");
        });

        statusCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(item);
                    if ("ACTIVE".equals(item)) {
                        setStyle("-fx-text-fill: -t-success; -fx-font-weight: bold;");
                    } else if ("EXPIRED".equals(item)) {
                        setStyle("-fx-text-fill: -t-danger;");
                    } else if ("UPCOMING".equals(item)) {
                        setStyle("-fx-text-fill: #0284c7;");
                    } else {
                        setStyle("-fx-text-fill: -color-text-muted;");
                    }
                }
            }
        });

        actionCol.setCellFactory(col -> new TableCell<>() {
            private final Button editBtn = new Button("Edit");
            private final Button toggleBtn = new Button();
            private final Button deleteBtn = new Button("🗑");
            private final HBox pane = new HBox(6, editBtn, toggleBtn, deleteBtn);

            {
                editBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: -color-primary; -fx-font-size: 11px; -fx-font-weight: bold; -fx-cursor: hand;");
                editBtn.setOnAction(e -> {
                    PromotionOffer offer = getTableView().getItems().get(getIndex());
                    openOfferDialog(offer);
                });

                deleteBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: -t-danger; -fx-cursor: hand;");
                deleteBtn.setOnAction(e -> {
                    PromotionOffer offer = getTableView().getItems().get(getIndex());
                    if (AlertUtil.showConfirm("Delete Offer", null, "Are you sure you want to delete offer: " + offer.getName() + "?")) {
                        promotionDAO.deleteOffer(offer.getId());
                        PromotionEngine.getInstance().invalidateCache();
                        loadOffers();
                    }
                });

                toggleBtn.setOnAction(e -> {
                    PromotionOffer offer = getTableView().getItems().get(getIndex());
                    boolean newStatus = !offer.isActive();
                    promotionDAO.updateOfferStatus(offer.getId(), newStatus);
                    offer.setActive(newStatus);
                    PromotionEngine.getInstance().invalidateCache();
                    offersTable.refresh();
                });
            }

            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) {
                    setGraphic(null);
                } else {
                    PromotionOffer offer = getTableView().getItems().get(getIndex());
                    toggleBtn.setText(offer.isActive() ? "Disable" : "Enable");
                    toggleBtn.setStyle(offer.isActive()
                            ? "-fx-background-color: transparent; -fx-text-fill: -t-warning; -fx-font-size: 11px; -fx-cursor: hand;"
                            : "-fx-background-color: transparent; -fx-text-fill: -t-success; -fx-font-size: 11px; -fx-cursor: hand;");
                    setGraphic(pane);
                }
            }
        });
    }

    private void loadOffers() {
        try {
            List<PromotionOffer> list = promotionDAO.getAllOffers();
            offersTable.setItems(FXCollections.observableArrayList(list));
        } catch (Exception e) {
            logger.error("Failed to load promotion offers", e);
            AlertUtil.showError("Error", "Could not load promotional offers: " + e.getMessage());
        }
    }

    @FXML
    private void handleNewOffer() {
        openOfferDialog(null);
    }

    private void openOfferDialog(PromotionOffer existingOffer) {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/promotion_form.fxml"));
            VBox dialogRoot = loader.load();
            PromotionFormDialogController controller = loader.getController();
            if (existingOffer != null) {
                controller.setOffer(existingOffer);
            }

            Stage dialog = new Stage();
            dialog.setTitle(existingOffer != null ? "Edit Promotional Scheme" : "Create Promotional Scheme");
            UiUtil.configureResponsiveModal(dialog, UiUtil.getActiveWindow(), 680, 720);
            dialog.setScene(UiUtil.createStyledScene(getClass(), dialogRoot));
            dialog.showAndWait();

            if (controller.isSaved() && controller.getOffer() != null) {
                boolean isEdit = existingOffer != null && existingOffer.getId() > 0;
                if (promotionDAO.saveOffer(controller.getOffer())) {
                    PromotionEngine.getInstance().invalidateCache();
                    loadOffers();
                    AlertUtil.showInfo(isEdit ? "Offer Updated" : "Offer Created",
                            "Promotional scheme '" + controller.getOffer().getName() + "' saved successfully.");
                } else {
                    AlertUtil.showError("Save Failed", "Could not save promotional scheme to database.");
                }
            }
        } catch (Exception e) {
            logger.error("Failed to open promotion dialog", e);
            AlertUtil.showError("Error", "Failed to open offer form: " + e.getMessage());
        }
    }

    @FXML
    private void handleClose() {
        Stage stage = (Stage) offersTable.getScene().getWindow();
        if (stage != null) {
            stage.close();
        }
    }
}
