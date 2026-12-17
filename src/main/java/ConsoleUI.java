import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Scanner;
import java.util.concurrent.atomic.AtomicBoolean;

import model.FileResult;
import model.SearchCriteria;
import model.SearchStats;
import service.SearchService;

/** ThreadSeek console user interface. */
public class ConsoleUI {

    // ---------- DISPLAY OPTIONS ----------
    // Colours and box characters are ON by default.
    // Turn them off with:  -Dthreadseek.color=false   or   -Dthreadseek.ascii=true
    private static final boolean COLOR =
            System.getenv("NO_COLOR") == null
            && !"false".equalsIgnoreCase(System.getProperty("threadseek.color", "true"));

    private static final boolean UNICODE =
            !"true".equalsIgnoreCase(System.getProperty("threadseek.ascii", "false"));

    // ---------- COLORS ----------
    private static final String RESET = "\u001B[0m";
    private static final String CYAN = "\u001B[36m";
    private static final String BRIGHT_CYAN = "\u001B[96m";
    private static final String GREEN = "\u001B[32m";
    private static final String YELLOW = "\u001B[33m";
    private static final String RED = "\u001B[31m";
    private static final String WHITE = "\u001B[97m";
    private static final String GRAY = "\u001B[90m";
    private static final String BOLD = "\u001B[1m";

    // ---------- BOX CHARACTERS ----------
    private static final String TL = UNICODE ? "╔" : "+";
    private static final String TR = UNICODE ? "╗" : "+";
    private static final String BL = UNICODE ? "╚" : "+";
    private static final String BR = UNICODE ? "╝" : "+";
    private static final String H  = UNICODE ? "═" : "=";
    private static final String V  = UNICODE ? "║" : "|";
    private static final String LINE_CHAR = UNICODE ? "─" : "-";

    private static final int PAGE_SIZE = 10;

    private final Scanner scanner = new Scanner(System.in);
    private final SearchService searchService;
    private final HistoryService historyService;

    public ConsoleUI(SearchService searchService, HistoryService historyService) {
        this.searchService = searchService;
        this.historyService = historyService;

    }

    // ---------- COLOR HELPER ----------
    private String color(String text, String code) {
        return COLOR ? code + text + RESET : text;
    }

    // ---------- INPUT HELPER ----------
    /** Reads a line. If the input is closed (Ctrl+D / Ctrl+Z) the program exits cleanly. */
    private String readLine() {
        if (!scanner.hasNextLine()) {
            exitApplication();
            System.exit(0);
        }
        return scanner.nextLine();
    }

    // ---------- START APPLICATION ----------
    public void start() {

        showWelcome();

        while (true) {
            showMenu();

            System.out.print(color("\n  Select an option  > ", BRIGHT_CYAN));
            String choice = readLine().trim();

            switch (choice) {
                case "1":
                    searchFiles();
                    break;
                case "2":
                    viewHistory();
                    break;
                case "3":
                    showHelp();
                    break;
                case "4":
                    exitApplication();
                    return;
                default:
                    error("Invalid option. Please select 1, 2, 3 or 4.");
            }

            pause();
        }
    }

    // ---------- WELCOME SCREEN ----------
    private void showWelcome() {
        int w = 50;
        System.out.println();
        System.out.println(color("  " + TL + repeat(H, w) + TR, CYAN));
        System.out.println(color("  " + V + center("", w) + V, CYAN));
        System.out.println(color("  " + V + center("T H R E A D S E E K", w) + V, BRIGHT_CYAN + BOLD));
        System.out.println(color("  " + V + center("", w) + V, CYAN));
        System.out.println(color("  " + V + center("SMART FILE DISCOVERY SYSTEM", w) + V, WHITE));
        System.out.println(color("  " + V + center("", w) + V, CYAN));
        System.out.println(color("  " + BL + repeat(H, w) + BR, CYAN));

        System.out.println();
        System.out.println(color("  SYSTEM STATUS : READY", GREEN + BOLD));
        System.out.println(color("  VERSION       : 1.0", GRAY));
        System.out.println(color("  MODE          : CONSOLE", GRAY));
        System.out.println();
    }

    // ---------- MAIN MENU ----------
    private void showMenu() {
        line();
        System.out.println(color("                     MAIN MENU", BRIGHT_CYAN + BOLD));
        line();
        System.out.println();
        System.out.println(color("    [1]", CYAN) + color("  Search Files", WHITE));
        System.out.println(color("    [2]", CYAN) + color("  View Search History", WHITE));
        System.out.println(color("    [3]", CYAN) + color("  Help & Information", WHITE));
        System.out.println(color("    [4]", RED) + color("  Exit Application", WHITE));
        System.out.println();
        line();
    }

    // =====================================================================
    //  SEARCH
    // =====================================================================
    private void searchFiles() {

        heading("NEW FILE SEARCH");
        System.out.println(color("  Enter the details below to configure your search.", GRAY));
        System.out.println(color("  Leave the name or extension blank to match any.", GRAY));
        System.out.println();

        // File name (blank = any)
        System.out.print(color("  File name / keyword : ", CYAN));
        String name = readLine().trim();

        // Extension
        String extension = readExtension();

        // Location
        System.out.println();
        List<File> roots = chooseLocation();
        if (roots == null) {
            warning("Search cancelled.");
            return;
        }

        // Sizes
        System.out.println();
        double[] sizesMb = readSizeRange();
        long minSize = (long) (sizesMb[0] * 1024L * 1024L);
        long maxSize = sizesMb[1] == 0 ? Long.MAX_VALUE : (long) (sizesMb[1] * 1024L * 1024L);

        // Build the criteria
        SearchCriteria criteria = new SearchCriteria();
        criteria.setKeyword(name);
        criteria.setExtension(extension);
        criteria.setMinSize(minSize);
        criteria.setMaxSize(maxSize);
        criteria.setRoots(roots);

        showSearchConfiguration(name, extension, roots, sizesMb[0], sizesMb[1]);

        // Protect the user from an accidental "match everything" search
        if (name.isEmpty() && extension.isEmpty() && minSize == 0 && maxSize == Long.MAX_VALUE) {
            warning("No name, extension or size filter: this matches EVERY file.");
            if (!askYesNo("Continue anyway?")) {
                warning("Search cancelled.");
                return;
            }
        }

        runSearch(criteria);
    }

    private void runSearch(SearchCriteria criteria) {

        System.out.println();
        heading("SEARCH IN PROGRESS");

        SearchStats stats = new SearchStats();
        AtomicBoolean running = new AtomicBoolean(true);

        // Spinner thread: only shows progress, it never touches the search itself.
        Thread spinner = new Thread(() -> {
            String[] frames = {"|", "/", "-", "\\"};
            int i = 0;
            while (running.get()) {
                System.out.print("\r" + color("  Searching " + frames[i++ % 4], CYAN)
                        + "   scanned: " + stats.getFilesScanned()
                        + "   found: " + stats.getFilesMatched()
                        + "   skipped folders: " + stats.getDirsSkipped() + "   ");
                System.out.flush();
                try {
                    Thread.sleep(150);
                } catch (InterruptedException e) {
                    return;
                }
            }
        });
        spinner.setDaemon(true);
        spinner.start();

        List<FileResult> results;
        try {
            results = searchService.search(criteria, stats);
            if (results == null) results = Collections.emptyList();
        } catch (Exception e) {
            stopSpinner(running, spinner);
            error("Search failed: " + e.getMessage());
            return;
        }
        stopSpinner(running, spinner);

        success("Search completed.");

        results = new ArrayList<>(results);
        results.sort(Comparator
                .comparing((FileResult r) -> r.getFileName().toLowerCase())
                .thenComparing(FileResult::getFilePath));

        displayResults(results, stats.getFilesMatched());
        displayStatistics(stats);
        saveToHistory(criteria, stats);
    }

    private void stopSpinner(AtomicBoolean running, Thread spinner) {
        running.set(false);
        try {
            spinner.join(1000);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        System.out.print("\r" + repeat(" ", 100) + "\r");
    }

    private void saveToHistory(SearchCriteria criteria, SearchStats stats) {
        if (historyService == null) return;
        try {
            historyService.save(criteria, (int) stats.getFilesMatched(),
                    stats.getTimeTaken() / 1000.0);
            success("Search saved to history.");
        } catch (RuntimeException e) {
            warning("Search was NOT saved to history: " + e.getMessage());
        }
    }