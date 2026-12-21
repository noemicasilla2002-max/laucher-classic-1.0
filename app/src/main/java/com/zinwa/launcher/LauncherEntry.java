package com.zinwa.launcher;

final class LauncherEntry {
    static final int APP = 0;
    static final int FOLDER = 1;
    static final int MANUAL = 2;

    final String id;
    final String label;
    final int type;

    LauncherEntry(String id, String label, int type) {
        this.id = id;
        this.label = label;
        this.type = type;
    }
}
