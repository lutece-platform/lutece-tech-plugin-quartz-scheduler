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
package fr.paris.lutece.plugins.scheduler.quartz.service;

import java.io.IOException;
import java.io.InputStream;
import java.util.Date;
import java.util.Properties;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.quartz.JobDetail;
import org.quartz.JobKey;
import org.quartz.ObjectAlreadyExistsException;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.SchedulerFactory;
import org.quartz.Trigger;
import org.quartz.Trigger.TriggerState;
import org.quartz.TriggerBuilder;
import org.quartz.TriggerKey;
import org.quartz.impl.StdSchedulerFactory;

import fr.paris.lutece.plugins.scheduler.quartz.Constants;
import fr.paris.lutece.plugins.scheduler.quartz.job.DaemonEntryJobListener;
import fr.paris.lutece.plugins.scheduler.quartz.job.LuteceJobFactory;
import fr.paris.lutece.portal.service.init.WebConfResourceLocator;
import io.github.classgraph.ResourceList;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.Destroyed;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.spi.CDI;
import jakarta.inject.Inject;
import jakarta.servlet.ServletContext;

/**
 * JobSchedulerService. Manages the creation and lifecycle of the two Quartz scheduler (local and clustered) based on the plugin configuration.
 */
@ApplicationScoped
public class JobSchedulerService
{
    private static final String LOCAL_SCHEDULER_PROPERTIES_FILENAME = "**quartz-local.properties";
    private static final String CLUSTERED_SCHEDULER_PROPERTIES_FILENAME = "**quartz-cluster.properties";
    private static final String DELAYED_TRIGGER_NAME_SUFFIX = "_delayed";

    private Logger _logger = LogManager.getLogger( "lutece.scheduler.quartz" );
    @ConfigProperty( name = "quartzscheduler.cluster.enable", defaultValue = "false" )
    @Inject
    private boolean _clusterEnabled;
    private Scheduler _localScheduler;
    private Scheduler _clusteredScheduler;
    // set once the start of the scheduler succeeded: before, it is not expected to run the jobs
    private volatile boolean _bLocalStarted;
    private volatile boolean _bClusteredStarted;
    private volatile boolean _bShuttingDown;

    JobSchedulerService( )
    {
        // Ctor
    }

    /**
     * Constructor for the tests, outside of a CDI container
     *
     * @param bClusterEnabled
     *            true to start the clustered scheduler too
     */
    JobSchedulerService( boolean bClusterEnabled )
    {
        _clusterEnabled = bClusterEnabled;
    }

    @PostConstruct
    void initJobSchedulerService( )
    {
        initSchedulers( loadProperties( LOCAL_SCHEDULER_PROPERTIES_FILENAME ),
                _clusterEnabled ? loadProperties( CLUSTERED_SCHEDULER_PROPERTIES_FILENAME ) : null );
    }

    /**
     * Creates and starts the local scheduler, and the clustered one when the cluster is enabled
     *
     * @param localProperties
     *            the Quartz properties of the local scheduler
     * @param clusterProperties
     *            the Quartz properties of the clustered scheduler, ignored when the cluster is not enabled
     */
    void initSchedulers( Properties localProperties, Properties clusterProperties )
    {
        try
        {
            SchedulerFactory factory = new StdSchedulerFactory( localProperties );
            _localScheduler = factory.getScheduler( );
            _localScheduler.setJobFactory( new LuteceJobFactory( ) );
            _localScheduler.getListenerManager( ).addJobListener( new DaemonEntryJobListener( ) );
            _localScheduler.start( );
            _bLocalStarted = true;
            _logger.info( "Lutece local job scheduler started." );
        }
        catch( SchedulerException e )
        {
            _logger.error( "Error starting the Lutece local job scheduler ", e );
        }
        try
        {
            if ( _clusterEnabled )
            {
                SchedulerFactory clusteredFactory = new StdSchedulerFactory( clusterProperties );
                _clusteredScheduler = clusteredFactory.getScheduler( );
                _clusteredScheduler.setJobFactory( new LuteceJobFactory( ) );
                _clusteredScheduler.getListenerManager( ).addJobListener( new DaemonEntryJobListener( ) );
                _clusteredScheduler.start( );
                _bClusteredStarted = true;
                _logger.info( "Lutece clustered job scheduler started." );
            }
        }
        catch( SchedulerException e )
        {
            _logger.error( "Error starting the Lutece clustered job scheduler ", e );
        }
    }

    private Properties loadProperties( String strSchedulerFileName )
    {
        Properties properties = null;
        ResourceList resourceList = WebConfResourceLocator.getResourcesMatchingWildcard( strSchedulerFileName );
        if ( 1 == resourceList.size( ) )
        {
            try
            {
                InputStream is = Thread.currentThread( ).getContextClassLoader( ).getResourceAsStream( resourceList.get( 0 ).getPath( ) );
                properties = new Properties( );
                properties.load( is );
            }
            catch( IOException e )
            {
                _logger.error( "The scheduler properties file {} cannot be read", strSchedulerFileName, e );
            }
        }
        else
        {
            _logger.error( "The scheduler is not configured: {} file(s) match {}, one is expected", resourceList.size( ), strSchedulerFileName );
        }
        return properties;
    }

    /**
     * Returns the unique instance of the {@link JobSchedulerService} service.
     * 
     * <p>
     * This method is deprecated and is provided for backward compatibility only.
     * For new code, use dependency injection with {@code @Inject} to obtain the
     * {@link JobSchedulerService} instance instead.
     * </p>
     * 
     * @return The unique instance of {@link JobSchedulerService}.
     * 
     * @deprecated Use {@code @Inject} to obtain the {@link JobSchedulerService}
     *             instance. This method will be removed in future versions.
     */
    @Deprecated( since = "8.0", forRemoval = true )
    public static JobSchedulerService getInstance( )
    {
        return CDI.current( ).select( JobSchedulerService.class ).get( );
    }

    /**
     * Schedule a job according cron information
     * 
     * @param job
     *            The Job to schedule
     * @param trigger
     *            The Cron trigger
     * @return Date
     */
    public Date scheduleJob( JobDetail job, Trigger trigger )
    {
        Date date = null;

        if ( isClusteredJob( job ) )
        {
            try
            {
                if ( !_clusteredScheduler.checkExists( job.getKey( ) ) )
                {
                    date = _clusteredScheduler.scheduleJob( job, trigger );
                    _logger.debug( "New clustered job scheduled : {}", job.getKey( ).getName( ) );
                }
            }
            catch( SchedulerException e )
            {
                _logger.error( "Error scheduling clustered job {}", job.getKey( ).getName( ), e );
            }
        }
        else
        {
            if ( _localScheduler != null )
            {
                try
                {
                    date = _localScheduler.scheduleJob( job, trigger );
                    _logger.debug( "New local job scheduled : {}", job.getKey( ).getName( ) );
                }
                catch( SchedulerException e )
                {
                    _logger.error( "Error scheduling local job {}", job.getKey( ).getName( ), e );
                }
            }
            else
            {
                _logger.warn( "The job {} is not scheduled: the local scheduler is not started", job.getKey( ).getName( ) );
            }
        }
        return date;
    }

    public void unscheduleJob( String jobId )
    {
        try
        {
            if ( _localScheduler != null )
            {
                _localScheduler.deleteJob( new JobKey( jobId, Constants.DEFAULT_GROUP ) );
            }
            if ( _clusteredScheduler != null )
            {
                _clusteredScheduler.deleteJob( new JobKey( jobId, Constants.DEFAULT_GROUP ) );
            }
        }
        catch( SchedulerException e )
        {
            _logger.error( "Error unscheduling the job {}", jobId, e );
        }
    }

    public Date executeJob( JobKey jobKey )
    {
        return executeJob( jobKey, 0L );
    }

    /**
     * Runs a job once more, in addition to its schedule
     *
     * @param jobKey
     *            the key of the job
     * @param lDelay
     *            the delay before the run in milliseconds, 0 to run now. Only one delayed run waits for a job: the earliest one.
     * @return the date of the run, null if the job is not known
     */
    public Date executeJob( JobKey jobKey, long lDelay )
    {
        Date date = null;
        try
        {
            if ( _localScheduler != null )
            {
                JobDetail jobDetail = _localScheduler.getJobDetail( jobKey );
                if ( null != jobDetail )
                {
                    date = triggerJob( _localScheduler, jobKey, lDelay );
                }
            }
            if ( _clusteredScheduler != null && null == date )
            {
                JobDetail jobDetail = _clusteredScheduler.getJobDetail( jobKey );
                if ( null != jobDetail )
                {
                    date = triggerJob( _clusteredScheduler, jobKey, lDelay );
                }
            }
        }
        catch( SchedulerException e )
        {
            _logger.error( "Error triggering the job {}", jobKey, e );
        }
        return date;
    }

    private static Date triggerJob( Scheduler scheduler, JobKey jobKey, long lDelay ) throws SchedulerException
    {
        if ( lDelay <= 0 )
        {
            scheduler.triggerJob( jobKey );
            return new Date( );
        }

        // One waiting run per job: a daemon that asks for another try at the end of each run must not pile them up
        TriggerKey triggerKey = new TriggerKey( jobKey.getName( ) + DELAYED_TRIGGER_NAME_SUFFIX, jobKey.getGroup( ) );
        Trigger trigger = TriggerBuilder.newTrigger( ).withIdentity( triggerKey ).forJob( jobKey ).startAt( new Date( System.currentTimeMillis( ) + lDelay ) )
                .build( );
        Trigger waiting = scheduler.getTrigger( triggerKey );

        // No next date: it is the trigger of the run that asks for another one
        if ( waiting != null && waiting.getNextFireTime( ) != null && !waiting.getNextFireTime( ).after( trigger.getStartTime( ) )
                && scheduler.getTriggerState( triggerKey ) != TriggerState.ERROR )
        {
            return waiting.getNextFireTime( );
        }

        Date date = scheduler.rescheduleJob( triggerKey, trigger );

        if ( date == null )
        {
            try
            {
                date = scheduler.scheduleJob( trigger );
            }
            catch( ObjectAlreadyExistsException e )
            {
                // another instance has just asked for the same run
                date = trigger.getStartTime( );
            }
        }

        return date;
    }

    /**
     * Tells whether the Quartz schedulers can run the jobs: each scheduler whose start succeeded must be neither shut down nor in standby (LUT-36341).
     * <p>
     * Always true before the start of a scheduler, and once the shutdown of this service has begun, so that a normal stop of the application never
     * reports a dead scheduler. A scheduler whose start failed is not checked: the failure is logged at the start.
     * </p>
     * <p>
     * Reads only the in-memory state of the schedulers, never their job store: the clustered one is in the database, and the liveness probe must not
     * depend on it.
     * </p>
     *
     * @return true if the schedulers that were started can run the jobs
     */
    public boolean isAlive( )
    {
        return _bShuttingDown || ( isAlive( _localScheduler, _bLocalStarted, "local" ) && isAlive( _clusteredScheduler, _bClusteredStarted, "clustered" ) );
    }

    private boolean isAlive( Scheduler scheduler, boolean bStarted, String strSchedulerName )
    {
        if ( scheduler == null || !bStarted )
        {
            return true;
        }
        try
        {
            return !scheduler.isShutdown( ) && !scheduler.isInStandbyMode( );
        }
        catch( SchedulerException e )
        {
            _logger.warn( "Unable to read the state of the Lutece {} job scheduler", strSchedulerName, e );
            return false;
        }
    }

    /**
     * Tells whether a job is scheduled in the clustered scheduler rather than in the local one, as {@link #scheduleJob(JobDetail, Trigger)} does.
     * Reads only the job and the configuration, never the job store.
     *
     * @param job
     *            the job
     * @return true if the job is scheduled in the clustered scheduler
     */
    public boolean isClusteredJob( JobDetail job )
    {
        return _clusterEnabled && _clusteredScheduler != null
                && Boolean.parseBoolean( (String) job.getJobDataMap( ).get( Constants.DAEMON_CLUSTERED_JOB_MAP_KEY ) );
    }

    /**
     * Tells whether a trigger of the local scheduler can fire again: it exists and is neither complete nor in error. A paused or blocked trigger can
     * fire again (LUT-36341).
     * <p>
     * Only the local scheduler is read: its job store is in memory (RAMJobStore). The clustered scheduler is never read here, because its job store is
     * the database: this method is called by the liveness probe, which must not depend on the database (a slow database would make the probe time
     * out and restart the instance; the readiness probe checks the database).
     * </p>
     *
     * @param triggerKey
     *            the key of the trigger
     * @return false if the local scheduler does not have the trigger, or if it can no longer fire; true if the state cannot be read (shut down
     *         scheduler): a dead scheduler is told by {@link #isAlive()}
     */
    public boolean canFireAgainLocally( TriggerKey triggerKey )
    {
        if ( _localScheduler == null )
        {
            return false;
        }
        try
        {
            TriggerState state = _localScheduler.getTriggerState( triggerKey );
            return state != TriggerState.NONE && state != TriggerState.COMPLETE && state != TriggerState.ERROR;
        }
        catch( SchedulerException e )
        {
            _logger.debug( "Unable to read the state of the trigger {}", triggerKey, e );
            return true;
        }
    }

    /**
     * @return the local scheduler, for the tests
     */
    Scheduler getLocalScheduler( )
    {
        return _localScheduler;
    }

    /**
     * @return the clustered scheduler, for the tests
     */
    Scheduler getClusteredScheduler( )
    {
        return _clusteredScheduler;
    }

    void contextDestroyed( @Observes @Priority( value = 2 ) @Destroyed( ApplicationScoped.class ) ServletContext context )
    {
        _logger.debug( "JobSchedulerService is shuting down" );
        // the schedulers are shut down on purpose: they are not reported dead
        _bShuttingDown = true;

        try
        {
            if ( _localScheduler != null )
            {
                _localScheduler.shutdown( );
                _logger.info( "Lutece local job scheduler stopped." );
            }
            if ( _clusteredScheduler != null )
            {
                _clusteredScheduler.shutdown( );
                _logger.info( "Lutece clustered job scheduler stopped." );
            }
        }
        catch( SchedulerException e )
        {
            _logger.error( "Error shuting down the Lutece job scheduler ", e );
        }
    }

    /**
     * Shutdown the service (Called by the core while the webapp is destroyed)
     * 
     * <p>
     * This method is deprecated and is provided for backward compatibility only.
     * For new code, use dependency injection with {@code @Inject} to obtain the
     * {@link JobSchedulerService} instance instead.
     * </p>
     * 
     * @deprecated Use {@code @Inject} to obtain the {@link JobSchedulerService}
     *             instance. This method will be removed in future versions.
     */
    @Deprecated( since = "8.0", forRemoval = true )
    public static void shutdown( )
    {
        CDI.current( ).select( JobSchedulerService.class ).get( ).contextDestroyed( null );
    }

}
