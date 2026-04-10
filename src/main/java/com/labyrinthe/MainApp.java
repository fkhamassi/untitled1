package com.labyrinthe;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.*;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.util.*;

public class MainApp extends Application {

    private static final int    ROWS  = 15;
    private static final int    COLS  = 15;
    private static final int    ISO_X = 18;
    private static final int    ISO_Y = 9;
    private static final int    WALL  = 22;

    private Maze  maze;
    private Node  startNode  = null;
    private Node  targetNode = null;

    private Canvas          canvas;
    private GraphicsContext gc;

    private static final Color C_FLOOR_A  = Color.web("#1C1C2E");
    private static final Color C_FLOOR_B  = Color.web("#263150");
    private static final Color C_WALL_TOP = Color.web("#B0BEC5");
    private static final Color C_WALL_L   = Color.web("#607D8B");
    private static final Color C_WALL_R   = Color.web("#455A64");
    private static final Color C_START    = Color.LIMEGREEN;
    private static final Color C_TARGET   = Color.web("#FF1744");
    private static final Color C_BFS      = Color.web("#0288D1");
    private static final Color C_DFS      = Color.web("#7B1FA2");
    private static final Color C_PATH_BFS = Color.web("#00E676");
    private static final Color C_PATH_DFS = Color.web("#FF6D00");
    private static final Color C_GROUND   = Color.web("#080815");

    private Color currentPath = C_PATH_BFS;

    private Label   statusLbl, statsLbl;
    private Slider  speedSlider;
    private Button  pauseBtn;
    private boolean running  = false;
    private boolean paused   = false;
    private int     visited  = 0;
    private long    algoStartNanos = 0L;
    private Timeline activeTimeline = null;
    private double timelineBaseDelayMs = 1.0;
    private boolean dfsRecRunning = false;
    private final Object dfsPauseLock = new Object();

    private enum Mode { MUR, DEPART, ARRIVEE }
    private Mode mode = Mode.MUR;

    private int     offX, offY;
    private int     panX = 0, panY = 0;
    private double  zoom = 1.0;
    private int     rotation   = 0;
    private double  dragStartX, dragStartY;
    private boolean isPanning  = false;
    private boolean isRotating = false;

    @Override
    public void start(Stage stage) {
        maze   = new Maze(ROWS, COLS);
        canvas = new Canvas(820, 650);
        gc     = canvas.getGraphicsContext2D();

        recalcOffset();
        draw();

        canvas.setOnMousePressed(e -> {
            dragStartX = e.getX();
            dragStartY = e.getY();
            isPanning  = false;
            isRotating = false;
        });

        canvas.setOnMouseDragged(e -> {
            double dx = e.getX() - dragStartX;
            double dy = e.getY() - dragStartY;
            if (e.getButton() == MouseButton.PRIMARY) {
                if (Math.abs(dx) > 3 || Math.abs(dy) > 3) isPanning = true;
                panX += (int) dx;
                panY += (int) dy;
            } else if (e.getButton() == MouseButton.SECONDARY) {
                isRotating = true;
            }
            dragStartX = e.getX();
            dragStartY = e.getY();
            draw();
        });

        canvas.setOnMouseClicked(e -> {
            if (isPanning || isRotating) return;
            if (e.getButton() == MouseButton.SECONDARY) {
                rotation = (rotation + 1) % 4;
                draw();
                return;
            }
            int[] cell = pixelToCell((int) e.getX(), (int) e.getY());
            if (cell != null) onCellClick(cell[0], cell[1]);
        });

        canvas.setOnScroll(e -> {
            double factor = e.getDeltaY() > 0 ? 1.1 : 0.9;
            zoom = Math.max(0.4, Math.min(3.0, zoom * factor));
            draw();
        });

        VBox controls = buildUI();
        StackPane canvasPane = new StackPane(canvas);
        canvasPane.setStyle("-fx-background-color:#080815;");
        BorderPane root = new BorderPane();
        root.setStyle("-fx-background-color:#080815;");
        root.setCenter(canvasPane);
        root.setRight(controls);

        Scene scene = new Scene(root, 1060, 650);
        canvas.widthProperty().bind(scene.widthProperty().subtract(240));
        canvas.heightProperty().bind(scene.heightProperty());
        canvas.widthProperty().addListener(o  -> { recalcOffset(); draw(); });
        canvas.heightProperty().addListener(o -> { recalcOffset(); draw(); });

        stage.setTitle("FST Tunis - Labyrinthe intelligent 3D");
        stage.setScene(scene);
        stage.show();
    }

    private void recalcOffset() {
        int gridW = (COLS + ROWS) * ISO_X;
        int gridH = (COLS + ROWS) * ISO_Y + WALL + 36;
        offX = (int)((canvas.getWidth()  - gridW) / 2) + ROWS * ISO_X;
        offY = (int)((canvas.getHeight() - gridH) / 2) + WALL + 30;
    }

    private int[] rotate(int r, int c) {
        int maxR = ROWS - 1, maxC = COLS - 1;
        switch (rotation) {
            case 1: return new int[]{ c,        maxR - r };
            case 2: return new int[]{ maxR - r, maxC - c };
            case 3: return new int[]{ maxC - c, r        };
            default: return new int[]{ r, c };
        }
    }

    private void draw() {
        gc.setFill(C_GROUND);
        gc.fillRect(0, 0, canvas.getWidth(), canvas.getHeight());
        for (int r = 0; r < ROWS; r++)
            for (int c = 0; c < COLS; c++)
                drawCell(r, c);
    }

    private void drawCell(int r, int c) {
        int[] rc = rotate(r, c);
        Node n = maze.getNode(rc[0], rc[1]);
        int[] p = cellToPixel(r, c);
        if (n.isWall) drawWall(p[0], p[1], C_WALL_TOP, C_WALL_L, C_WALL_R);
        else          drawFloor(p[0], p[1], getCellColor(rc[0], rc[1]));
    }

    private void drawFloor(int px, int py, Color top) {
        int ix = (int)(ISO_X * zoom), iy = (int)(ISO_Y * zoom);
        double[] xs = { px, px+ix, px, px-ix };
        double[] ys = { py, py+iy, py+2*iy, py+iy };
        gc.setFill(top); gc.fillPolygon(xs, ys, 4);
        gc.setStroke(Color.web("#0D0D2A")); gc.setLineWidth(0.5);
        gc.strokePolygon(xs, ys, 4);
    }

    private void drawWall(int px, int py, Color top, Color left, Color right) {
        int ix = (int)(ISO_X * zoom), iy = (int)(ISO_Y * zoom), h = (int)(WALL * zoom);

        double[] lxs = { px-ix, px,      px,        px-ix   };
        double[] lys = { py+iy, py+2*iy, py+2*iy-h, py+iy-h };
        gc.setFill(left); gc.fillPolygon(lxs, lys, 4);
        gc.setStroke(Color.web("#0D0D2A")); gc.setLineWidth(0.5);
        gc.strokePolygon(lxs, lys, 4);

        double[] rxs = { px,      px+ix,  px+ix,    px        };
        double[] rys = { py+2*iy, py+iy,  py+iy-h,  py+2*iy-h };
        gc.setFill(right); gc.fillPolygon(rxs, rys, 4);
        gc.strokePolygon(rxs, rys, 4);

        double[] txs = { px,   px+ix,   px,        px-ix   };
        double[] tys = { py-h, py+iy-h, py+2*iy-h, py+iy-h };
        gc.setFill(top); gc.fillPolygon(txs, tys, 4);
        gc.strokePolygon(txs, tys, 4);
    }

    private Color getCellColor(int r, int c) {
        Node n = maze.getNode(r, c);
        if (n == startNode)       return C_START;
        if (n == targetNode)      return C_TARGET;
        if (n.visitColor != null) return n.visitColor;
        return (r + c) % 2 == 0  ? C_FLOOR_A : C_FLOOR_B;
    }

    private int[] cellToPixel(int r, int c) {
        int ix = (int)(ISO_X * zoom), iy = (int)(ISO_Y * zoom);
        int px = (int)(offX * zoom) + panX + (c - r) * ix;
        int py = (int)(offY * zoom) + panY + (c + r) * iy;
        return new int[]{ px, py };
    }

    private int[] pixelToCell(int mx, int my) {
        int ix = (int)(ISO_X * zoom), iy = (int)(ISO_Y * zoom);
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                int[] p = cellToPixel(r, c);
                int dx = mx - p[0], dy = my - (p[1] + iy);
                if (Math.abs(dx * iy) + Math.abs(dy * ix) <= ix * iy)
                    return rotate(r, c);
            }
        }
        return null;
    }

    private void onCellClick(int r, int c) {
        if (running) return;
        Node n = maze.getNode(r, c);
        switch (mode) {
            case MUR     -> { if (n == startNode || n == targetNode) return; n.isWall = !n.isWall; }
            case DEPART  -> { if (n.isWall || n == targetNode) return; startNode = n; }
            case ARRIVEE -> { if (n.isWall || n == startNode)  return; targetNode = n; }
        }
        draw();
    }

    // ── BFS ──────────────────────────────────────────────────────────────────

    private void handleBFS() {
        if (startNode == null || targetNode == null || running) return;
        resetForAlgo(); running = true; paused = false; visited = 0; currentPath = C_PATH_BFS;
        algoStartNanos = System.nanoTime();
        if (pauseBtn != null) pauseBtn.setText("Pause");
        statusLbl.setText("BFS en cours…");
        Queue<Node> q = new LinkedList<>();
        q.add(startNode); startNode.isVisited = true;
        timelineBaseDelayMs = getDelay();

        Timeline[] tlRef = new Timeline[1];
        tlRef[0] = new Timeline(new KeyFrame(Duration.millis(timelineBaseDelayMs), e -> {
            if (!q.isEmpty()) {
                Node cur = q.poll(); visited++;
                if (cur == targetNode) {
                    tlRef[0].stop();
                    activeTimeline = null;
                    int d = compterChemin();
                    tracerChemin();
                    statusLbl.setText("✅ BFS Terminé");
                    statsLbl.setText(buildStats(d));
                    running = false; draw(); return;
                }
                for (Node nb : maze.getNeighbors(cur)) {
                    if (!nb.isVisited) {
                        nb.isVisited = true; nb.parent = cur; q.add(nb);
                        if (nb != targetNode) nb.visitColor = C_BFS;
                    }
                }
                draw();
            } else {
                tlRef[0].stop();
                activeTimeline = null;
                running = false;
                statusLbl.setText("❌ Aucun chemin");
                statsLbl.setText(buildStats(0));
            }
        }));
        tlRef[0].setCycleCount(Timeline.INDEFINITE);
        activeTimeline = tlRef[0];
        syncTimelineSpeed();
        tlRef[0].play();
    }

    // ── DFS ──────────────────────────────────────────────────────────────────

    private void handleDFSRec() {
        if (startNode == null || targetNode == null || running) return;
        currentPath = C_PATH_DFS;
        resetForAlgo();
        algoStartNanos = System.nanoTime();
        paused = false;
        activeTimeline = null;
        dfsRecRunning = true;
        if (pauseBtn != null) pauseBtn.setText("Pause");
        statusLbl.setText("DFS en cours…");
        running = true; visited = 0;
        new Thread(() -> {
            boolean found = dfsRec(startNode);
            int d = found ? compterChemin() : 0;
            if (found) tracerChemin();
            Platform.runLater(() -> {
                if (found) {
                    statusLbl.setText("✅ DFS Terminé");
                    statsLbl.setText(buildStats(d));
                } else {
                    statusLbl.setText("❌ Aucun chemin");
                    statsLbl.setText(buildStats(0));
                }
                running = false;
                paused = false;
                dfsRecRunning = false;
                if (pauseBtn != null) pauseBtn.setText("Pause");
                draw();
            });
        }).start();
    }

    private void handleDFSStack() {
        if (startNode == null || targetNode == null || running) return;
        currentPath = C_PATH_DFS;
        resetForAlgo();
        algoStartNanos = System.nanoTime();
        running = true; paused = false; visited = 0;
        if (pauseBtn != null) pauseBtn.setText("Pause");
        statusLbl.setText("DFS (pile) en cours…");

        Deque<Node> stack = new ArrayDeque<>();
        startNode.isVisited = true;
        stack.push(startNode);
        timelineBaseDelayMs = getDelay();

        Timeline[] tlRef = new Timeline[1];
        tlRef[0] = new Timeline(new KeyFrame(Duration.millis(timelineBaseDelayMs), e -> {
            if (!stack.isEmpty()) {
                Node cur = stack.pop();
                visited++;

                if (cur == targetNode) {
                    tlRef[0].stop();
                    activeTimeline = null;
                    int d = compterChemin();
                    tracerChemin();
                    statusLbl.setText("✅ DFS (pile) Terminé");
                    statsLbl.setText(buildStats(d));
                    running = false;
                    draw();
                    return;
                }

                if (cur != startNode && cur != targetNode) cur.visitColor = C_DFS;

                List<Node> neighbors = maze.getNeighbors(cur);
                for (int i = neighbors.size() - 1; i >= 0; i--) {
                    Node nb = neighbors.get(i);
                    if (!nb.isVisited) {
                        nb.isVisited = true;
                        nb.parent = cur;
                        stack.push(nb);
                    }
                }
                draw();
            } else {
                tlRef[0].stop();
                activeTimeline = null;
                running = false;
                statusLbl.setText("❌ Aucun chemin");
                statsLbl.setText(buildStats(0));
            }
        }));
        tlRef[0].setCycleCount(Timeline.INDEFINITE);
        activeTimeline = tlRef[0];
        syncTimelineSpeed();
        tlRef[0].play();
    }

    private void syncTimelineSpeed() {
        if (activeTimeline == null) return;
        double delay = Math.max(1.0, getDelay());
        double rate = timelineBaseDelayMs / delay;
        activeTimeline.setRate(Math.max(0.1, Math.min(30.0, rate)));
    }

    private boolean dfsRec(Node cur) {
        if (!waitIfNeededForDFSRec()) return false;
        if (!running) return false;
        if (cur == targetNode) return true;
        cur.isVisited = true; visited++;
        if (cur != startNode) { cur.visitColor = C_DFS; Platform.runLater(this::draw); }
        try { Thread.sleep((long) getDelay()); } catch (Exception ignored) {}
        for (Node nb : maze.getNeighbors(cur)) {
            if (!waitIfNeededForDFSRec()) return false;
            if (!running) return false;
            if (!nb.isVisited) {
                nb.parent = cur;
                if (dfsRec(nb)) return true;
            }
        }
        return false;
    }

    private boolean waitIfNeededForDFSRec() {
        synchronized (dfsPauseLock) {
            while (running && dfsRecRunning && paused) {
                try {
                    dfsPauseLock.wait();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
            return running;
        }
    }

    private void togglePauseResume() {
        if (!running) {
            statusLbl.setText("⚠ Aucun algorithme en cours");
            return;
        }

        if (activeTimeline != null) {
            if (!paused) {
                activeTimeline.pause();
                paused = true;
                if (pauseBtn != null) pauseBtn.setText("Reprendre");
                statusLbl.setText("⏸ En pause");
            } else {
                activeTimeline.play();
                paused = false;
                if (pauseBtn != null) pauseBtn.setText("Pause");
                statusLbl.setText("▶ Reprise");
            }
            return;
        }

        if (dfsRecRunning) {
            if (!paused) {
                paused = true;
                if (pauseBtn != null) pauseBtn.setText("Reprendre");
                statusLbl.setText("⏸ DFS Rec en pause");
            } else {
                synchronized (dfsPauseLock) {
                    paused = false;
                    dfsPauseLock.notifyAll();
                }
                if (pauseBtn != null) pauseBtn.setText("Pause");
                statusLbl.setText("▶ DFS Rec reprise");
            }
        } else {
            statusLbl.setText("⚠ Pause/Reprise indisponible");
        }
    }

    private void tracerChemin() {
        Node tmp = targetNode.parent;
        while (tmp != null && tmp != startNode) {
            tmp.visitColor = currentPath;
            tmp = tmp.parent;
        }
    }

    private int compterChemin() {
        int count = 0;
        Node tmp = targetNode.parent;
        while (tmp != null && tmp != startNode) {
            tmp = tmp.parent;
            count++;
        }
        return count + 1;
    }

    // ── Reset / Génération ───────────────────────────────────────────────────

    private void genererAuto() {
        resetTout();
        Random rand = new Random();
        for (int r = 0; r < ROWS; r++) for (int c = 0; c < COLS; c++)
            if (rand.nextDouble() < 0.28) maze.getNode(r, c).isWall = true;
        draw();
    }

    private void resetForAlgo() {
        for (int r = 0; r < ROWS; r++) for (int c = 0; c < COLS; c++) {
            Node n = maze.getNode(r, c); n.isVisited = false; n.parent = null;
            if (!n.isWall && n != startNode && n != targetNode) n.visitColor = null;
        }
        draw();
    }

    private void resetTout() {
        if (activeTimeline != null) {
            activeTimeline.stop();
            activeTimeline = null;
        }
        synchronized (dfsPauseLock) {
            dfsRecRunning = false;
            paused = false;
            dfsPauseLock.notifyAll();
        }
        startNode = null; targetNode = null; running = false;
        statusLbl.setText("Statut : Prêt"); statsLbl.setText("Stats : –");
        if (pauseBtn != null) pauseBtn.setText("Pause");
        for (int r = 0; r < ROWS; r++) for (int c = 0; c < COLS; c++) {
            Node n = maze.getNode(r, c);
            n.isWall = false; n.isVisited = false; n.parent = null; n.visitColor = null;
        }
        draw();
    }

    private String buildStats(int chemin) {
        long elapsedMs = (System.nanoTime() - algoStartNanos) / 1_000_000;
        return "Visites: " + visited + "   Chemin: " + chemin + "   Temps: " + elapsedMs + " ms";
    }

    private double getDelay() { return speedSlider.getMax() + speedSlider.getMin() - speedSlider.getValue(); }

    // ── UI ───────────────────────────────────────────────────────────────────

    private VBox buildUI() {
        VBox box = new VBox(10);
        box.setPadding(new Insets(16)); box.setPrefWidth(240);
        box.setStyle("-fx-background-color:#0D0D1A;-fx-border-color:#1A1A3E;-fx-border-width:0 0 0 2;");

        ToggleGroup tg = new ToggleGroup();
        RadioButton rbMur = radio("Mur",     Mode.MUR,     tg, true);
        RadioButton rbDep = radio("Départ",  Mode.DEPART,  tg, false);
        RadioButton rbArr = radio("Arrivée", Mode.ARRIVEE, tg, false);

        Button btnGen   = btn("Générer Auto", "#1B5E20");
        Button btnBFS   = btn("Lancer BFS",   "#0D47A1");
        Button btnDFSRec = btn("Lancer DFS Rec",   "#4A148C");
        Button btnDFSStack = btn("Lancer DFS Pile", "#6A1B9A");
        pauseBtn = btn("Pause", "#455A64");
        Button btnReset = btn("Tout Effacer", "#B71C1C");
        Button btnRot   = btn("Tourner Vue",  "#37474F");

        speedSlider = new Slider(10, 300, 120);
        speedSlider.valueProperty().addListener((obs, oldV, newV) -> syncTimelineSpeed());
        statusLbl   = lbl("Statut : Prêt", "#80CBC4", "12", true);
        statsLbl    = lbl("Stats : –",     "#CFD8DC", "11", false);
        statsLbl.setWrapText(true);
        Label helpLbl = lbl("Gauche = Déplacer\nClic Droit = Tourner\nMolette = Zoom", "#546E7A", "10", false);

        box.getChildren().addAll(
                lbl("Labyrinthe intelligent 3D", "#E0E0FF", "15", true), new Separator(),
                lbl("Mode clic :", "#5C6BC0", "11", false), rbMur, rbDep, rbArr,
                new Separator(), btnGen, btnBFS, btnDFSRec, btnDFSStack, pauseBtn, btnReset, btnRot,
                new Separator(), lbl("Vitesse :", "#7986CB", "11", false), speedSlider,
                new Separator(), statusLbl, statsLbl,
                new Separator(), helpLbl
        );

        btnBFS.setOnAction(e -> handleBFS());
            btnDFSRec.setOnAction(e -> handleDFSRec());
            btnDFSStack.setOnAction(e -> handleDFSStack());
            pauseBtn.setOnAction(e -> togglePauseResume());
        btnGen.setOnAction(e -> genererAuto());
        btnReset.setOnAction(e -> resetTout());
        btnRot.setOnAction(e -> { rotation = (rotation + 1) % 4; draw(); });

        return box;
    }

    private Label lbl(String t, String col, String sz, boolean bold) {
        Label l = new Label(t);
        l.setStyle("-fx-text-fill:" + col + ";-fx-font-size:" + sz + "px;" + (bold ? "-fx-font-weight:bold;" : ""));
        l.setWrapText(true); return l;
    }

    private Button btn(String t, String hex) {
        Button b = new Button(t); b.setMaxWidth(Double.MAX_VALUE);
        b.setStyle("-fx-background-color:" + hex + ";-fx-text-fill:white;-fx-font-weight:bold;"
                + "-fx-background-radius:6;-fx-cursor:hand;-fx-padding:8;");
        return b;
    }

    private RadioButton radio(String t, Mode m, ToggleGroup tg, boolean sel) {
        RadioButton rb = new RadioButton(t); rb.setToggleGroup(tg); rb.setSelected(sel);
        rb.setStyle("-fx-text-fill:#B0BEC5;-fx-font-size:11px;");
        rb.setOnAction(e -> mode = m); return rb;
    }

    public static void main(String[] args) { launch(args); }
}