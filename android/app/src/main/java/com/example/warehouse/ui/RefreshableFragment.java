package com.example.warehouse.ui;

/**
 * Implemented by all top-level section fragments so MainActivity can trigger coordinated refreshes.
 */
public interface RefreshableFragment {
    void refreshData();
}
