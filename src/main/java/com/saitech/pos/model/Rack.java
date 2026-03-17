package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class Rack {
    private int id;
    private String name;
    private String location;
    private String description;
    private String createdAt;
}