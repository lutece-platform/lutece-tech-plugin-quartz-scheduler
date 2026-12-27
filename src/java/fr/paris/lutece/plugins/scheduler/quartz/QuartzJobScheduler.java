/*
 * Copyright (c) 2002-2025, City of Paris
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions
 * are met:
 *
 *  1. Redistributions of source code must retain the above copyright notice
 *     and the following disclaimer.
 *
 *  2. Redistributions in binary form must reproduce the above copyright notice
 *     and the following disclaimer in the documentation and/or other materials
 *     provided with the distribution.
 *
 *  3. Neither the name of 'Mairie de Paris' nor 'Lutece' nor the names of its
 *     contributors may be used to endorse or promote products derived from
 *     this software without specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
 * AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
 * IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE
 * ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDERS OR CONTRIBUTORS BE
 * LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR
 * CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF
 * SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS
 * INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN
 * CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE)
 * ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE
 * POSSIBILITY OF SUCH DAMAGE.
 *
 * License 1.0
 */
package fr.paris.lutece.plugins.scheduler.quartz;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.quartz.CronScheduleBuilder;
import org.quartz.CronTrigger;
import org.quartz.JobKey;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.quartz.TriggerKey;
import org.quartz.impl.JobDetailImpl;

import fr.paris.lutece.plugins.scheduler.quartz.job.DaemonJob;
import fr.paris.lutece.plugins.scheduler.quartz.service.JobSchedulerService;
import fr.paris.lutece.portal.service.daemon.DaemonEntry;
import fr.paris.lutece.portal.service.daemon.IDaemonScheduler;
import fr.paris.lutece.portal.service.util.AppPropertiesService;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Alternative;
import jakarta.inject.Inject;

/**
 * Implementation of the IDaemonScheduler with Quartz scheduler.
 */
@ApplicationScoped
@Alternative
@Priority( 10 )
public class QuartzJobScheduler implements IDaemonScheduler
{
    private static final String TRIGGER_NAME_SUFFIX = "_trigger";
    private static final String CLUSTER_DIS_CONCURRENCY_PREFIX = "quartzscheduler.daemon.";
    private static final String CLUSTER_DIS_CONCURRENCY_SUFFIX = ".disallowedClusterConcurrentExecution";
    private static final String CRON_VALIDATION_TRIGGER_NAME = "dummy_for_validation";

    private Logger _logger = LogManager.getLogger( "lutece.scheduler.quartz" );
    @Inject
    private JobSchedulerService _jobSchedulerService;
    // the daemons scheduled in the local scheduler and not unscheduled, i.e. running for Lutece. Lock of countEndedSchedules, held by schedule and
    // unSchedule only to change the set: never during a call to Quartz, which may read the database (clustered scheduler).
    // The daemons of the clustered scheduler are not kept: their job store is the database, which the liveness probe must not read
    private final Set<String> _scheduledLocalDaemons = new HashSet<>( );
    // the Quartz schedulers are started by the first schedule, which creates the JobSchedulerService bean
    private volatile boolean _bStarted;
    private volatile boolean _bShuttingDown;

    /**
     * Constructor
     */
    public QuartzJobScheduler( )
    {
        // used by CDI
    }

    /**
     * Constructor for the tests, outside of a CDI container
     *
     * @param jobSchedulerService
     *            the service of the Quartz schedulers
     */
    QuartzJobScheduler( JobSchedulerService jobSchedulerService )
    {
        _jobSchedulerService = jobSchedulerService;
    }

    @Override
    public boolean enqueue( DaemonEntry entry, long nDelay, TimeUnit unit )
    {
        _jobSchedulerService.executeJob( new JobKey( entry.getId( ), Constants.DEFAULT_GROUP ), nDelay > 0 ? unit.toMillis( nDelay ) : 0L );
        return false;
    }

    @Override
    public void schedule( DaemonEntry entry, long nInitialDelay, TimeUnit unit )
    {
        JobDetailImpl jdi = new JobDetailImpl( );
        jdi.setJobClass( DaemonJob.class );
        jdi.getJobDataMap( ).put( Constants.DAEMON_ENTRY_ID_JOB_MAP_KEY, entry.getId( ) );
        jdi.getJobDataMap( ).put( Constants.DAEMON_CLUSTERED_JOB_MAP_KEY,
                AppPropertiesService.getProperty( CLUSTER_DIS_CONCURRENCY_PREFIX + entry.getId( ) + CLUSTER_DIS_CONCURRENCY_SUFFIX ) );
        jdi.setKey( new JobKey( entry.getId( ), Constants.DEFAULT_GROUP ) );

        // Check cron expression
        if ( null != entry.getCron( ) && !"".equals( entry.getCron( ) ) )
        {
            CronTrigger ct = TriggerBuilder.newTrigger( ).withIdentity( getTriggerKey( entry.getId( ) ) )
                    .withSchedule( CronScheduleBuilder.cronSchedule( entry.getCron( ) ) )
                    .build( );
            scheduleJob( entry, jdi, ct );
        }
        else
        {
            Trigger t = TriggerBuilder.newTrigger( ).withIdentity( getTriggerKey( entry.getId( ) ) )
                    .withSchedule(
                            SimpleScheduleBuilder.simpleSchedule( ).withIntervalInSeconds( Math.toIntExact( entry.getInterval( ) ) ).repeatForever( ) )
                    .build( );
            scheduleJob( entry, jdi, t );
        }
    }

    private void scheduleJob( DaemonEntry entry, JobDetailImpl jdi, Trigger trigger )
    {
        _jobSchedulerService.scheduleJob( jdi, trigger );
        _bStarted = true;
        // added once the job is scheduled, so that it is never counted while it is being scheduled.
        // Added even if Quartz refused the job: Lutece shows the daemon as running, so it is counted as an ended schedule
        if ( !_jobSchedulerService.isClusteredJob( jdi ) )
        {
            synchronized( _scheduledLocalDaemons )
            {
                _scheduledLocalDaemons.add( entry.getId( ) );
            }
        }
    }

    private static TriggerKey getTriggerKey( String strDaemonId )
    {
        return new TriggerKey( strDaemonId + TRIGGER_NAME_SUFFIX, Constants.DEFAULT_GROUP );
    }

    @Override
    public void unSchedule( DaemonEntry daemonEntry )
    {
        // removed before the job, under the lock of countEndedSchedules: a schedule being cancelled is never counted
        synchronized( _scheduledLocalDaemons )
        {
            _scheduledLocalDaemons.remove( daemonEntry.getId( ) );
        }
        _jobSchedulerService.unscheduleJob( daemonEntry.getId( ) );
    }

    @Override
    public void shutdown( )
    {
        // The schedulers are shut down by the JobSchedulerService, after this call: from now on, they are not reported dead
        _bShuttingDown = true;
    }

    /**
     * Tells whether the Quartz schedulers can run the daemons: false when the local scheduler, or the clustered one when the cluster is enabled, is
     * shut down or in standby after its start. Always true before the start and during the shutdown of the application, as the core scheduler.
     * <p>
     * Implements {@code IDaemonScheduler.isCoordinatorAlive( )} of lutece-core 8.1 (LUT-36336, LUT-36341). Without {@code @Override}, so that the
     * plugin still compiles with the cores that do not have this method.
     * </p>
     *
     * @return true if the Quartz schedulers are alive, and always true before the start and during the shutdown
     */
    public boolean isCoordinatorAlive( )
    {
        return _bShuttingDown || !_bStarted || _jobSchedulerService.isAlive( );
    }

    /**
     * Counts the daemons scheduled and not unscheduled (still shown as running) whose Quartz trigger can no longer fire: removed, complete, in error,
     * or never accepted by Quartz. 0 during the shutdown of the application.
     * <p>
     * Only the daemons of the local scheduler are counted, from its in-memory job store. The daemons of the clustered scheduler are not counted: its
     * job store is the database, and this count is read by the liveness probe at each call. A slow or blocked database would make the probe time out
     * and restart the instance, whereas the liveness must not depend on the database (the readiness probe checks it).
     * </p>
     * <p>
     * Implements {@code IDaemonScheduler.countEndedSchedules( )} of lutece-core 8.1 (LUT-36336, LUT-36341). Without {@code @Override}, so that the
     * plugin still compiles with the cores that do not have this method.
     * </p>
     *
     * @return the number of ended daemon schedules
     */
    public int countEndedSchedules( )
    {
        if ( _bShuttingDown )
        {
            return 0;
        }
        // read under the lock of the set, so that a schedule being cancelled is not counted (unSchedule removes the daemon before its job).
        // Local scheduler only (in memory): the liveness probe must never read the clustered job store, i.e. the database
        synchronized( _scheduledLocalDaemons )
        {
            return (int) _scheduledLocalDaemons.stream( ).filter( strDaemonId -> !_jobSchedulerService.canFireAgainLocally( getTriggerKey( strDaemonId ) ) )
                    .count( );
        }
    }

    @Override
    public boolean isValidCronExpression( String strDaemonCron )
    {
        boolean valid = false;
        if ( null != strDaemonCron && !"".equals( strDaemonCron ) )
        {
            try
            {
                TriggerBuilder.newTrigger( ).withIdentity( CRON_VALIDATION_TRIGGER_NAME, CRON_VALIDATION_TRIGGER_NAME )
                        .withSchedule( CronScheduleBuilder.cronSchedule( strDaemonCron ) )
                        .build( );
                valid = true;
            }
            catch( Exception e )
            {
                _logger.debug( "Invalid cron expression '{}'", strDaemonCron, e );
            }
        }
        return valid;
    }

}
