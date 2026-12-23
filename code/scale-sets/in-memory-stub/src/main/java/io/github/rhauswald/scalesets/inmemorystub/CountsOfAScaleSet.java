package io.github.rhauswald.scalesets.inmemorystub;

import io.github.rhauswald.scalesets.api.ScaleSetStatistics;

// The statistics of a scale set, counted now. The made-up GitHub counts an acquired job as assigned at once, so
// acquired and assigned are the same: the jobs assigned and not finished, running or not.
final class CountsOfAScaleSet {

    private CountsOfAScaleSet() {
    }

    static ScaleSetStatistics of(StateOfAMadeUpGitHub state, int scaleSetId) {
        int available = 0;
        int assigned = 0;
        int running = 0;
        for (MadeUpJob job : state.jobs().values()) {
            if (job.scaleSetId() != scaleSetId) {
                continue;
            }
            switch (job.state()) {
                case AVAILABLE -> available++;
                case ASSIGNED, SENT -> assigned++;
                case RUNNING -> {
                    assigned++;
                    running++;
                }
                case WAITING, FINISHED -> {
                }
            }
        }
        int registered = 0;
        int busy = 0;
        for (MadeUpRunner runner : state.runners().values()) {
            if (runner.scaleSetId() == scaleSetId) {
                registered++;
                busy += runner.job().isPresent() ? 1 : 0;
            }
        }
        return new ScaleSetStatistics(available, assigned, assigned, running, registered, busy, registered - busy);
    }
}
