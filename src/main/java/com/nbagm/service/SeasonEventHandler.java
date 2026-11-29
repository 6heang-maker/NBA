package com.nbagm.service;

import com.nbagm.entity.SaveGame;
import java.time.LocalDate;

/** Called once on entering a date, before its games, under the save lock and season transaction. */
public interface SeasonEventHandler {
    void onDate(SaveGame save, LocalDate date);

    default void onPreparationDate(SaveGame save, LocalDate date) {}

    default void onGameFinished(SaveGame save) {}
}
