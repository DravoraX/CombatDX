package com.javorax.combatdx;

record Limit(int seconds, int uses, Trigger trigger) {
    enum Trigger { AUTO, HIT, LAUNCH, CONSUME, PLACE, INTERACT }

    Limit {
        if (seconds < 1 || seconds > 86400 || uses < 1 || uses > 64 || trigger == null)
            throw new IllegalArgumentException("Choose 1–86400 seconds and 1–64 uses.");
    }
}
