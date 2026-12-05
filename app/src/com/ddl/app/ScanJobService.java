package com.ddl.app;

import android.app.job.JobParameters;
import android.app.job.JobService;

public class ScanJobService extends JobService {

    @Override
    public boolean onStartJob(final JobParameters params) {
        if (!Store.loggedIn(this)) {
            return false;
        }
        ScanEngine.start(this, new ScanEngine.Listener() {
            @Override
            public void onProgress(int done, int total, String name) {
            }

            @Override
            public void onDone(boolean ok, String error) {
                try {
                    jobFinished(params, false);
                } catch (Throwable ignored) {
                }
            }
        });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return false;
    }
}
