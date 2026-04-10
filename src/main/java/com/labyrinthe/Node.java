package com.labyrinthe;

import javafx.scene.paint.Color;

public class Node {
    public int x, y;
    public boolean isWall    = false;
    public boolean isVisited = false;
    public Node    parent    = null;
    public Color   visitColor = null;

    public Node(int x, int y) { this.x = x; this.y = y; }
}