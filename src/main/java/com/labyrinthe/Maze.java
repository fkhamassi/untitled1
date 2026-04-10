package com.labyrinthe;

import java.util.ArrayList;
import java.util.List;

public class Maze {
    private final int rows, cols;
    private final Node[][] grid;

    public Maze(int rows, int cols) {
        this.rows = rows;
        this.cols = cols;
        this.grid = new Node[rows][cols];
        for (int i = 0; i < rows; i++)
            for (int j = 0; j < cols; j++)
                grid[i][j] = new Node(i, j);
    }

    public List<Node> getNeighbors(Node node) {
        List<Node> neighbors = new ArrayList<>();
        int[][] dirs = {{-1,0},{1,0},{0,-1},{0,1}};
        for (int[] d : dirs) {
            int r = node.x + d[0];
            int c = node.y + d[1];
            if (r >= 0 && r < rows && c >= 0 && c < cols && !grid[r][c].isWall)
                neighbors.add(grid[r][c]);
        }
        return neighbors;
    }

    public Node getNode(int r, int c) { return grid[r][c]; }
    public int getRows() { return rows; }
    public int getCols() { return cols; }
}