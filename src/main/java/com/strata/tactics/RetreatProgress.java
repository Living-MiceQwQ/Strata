package com.strata.tactics;

/** Hysteresis belongs to the retreat episode, not the individual path search. */
public final class RetreatProgress {
    private long since=-1, defendUntil;
    private double x,y,z;
    private boolean reported;

    public void reset() { since=-1; defendUntil=0; reported=false; }
    public boolean stalled(long now,double px,double py,double pz) {
        double dx=x-px, dy=y-py, dz=z-pz;
        if (since<0 || dx*dx+dy*dy+dz*dz>=9) {
            since=now; x=px; y=py; z=pz; defendUntil=0;
        }
        if (now<defendUntil) return true;
        if (now-since<60) return false;
        defendUntil=now+80;
        since=defendUntil;
        return true;
    }
    public boolean firstReport() {
        if (reported) return false;
        reported=true;
        return true;
    }
}
