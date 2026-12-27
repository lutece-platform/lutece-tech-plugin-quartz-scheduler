/*
 * Copyright (c) 2002-2026, City of Paris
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.jboss.weld.junit5.EnableWeld;
import org.jboss.weld.junit5.WeldInitiator;
import org.jboss.weld.junit5.WeldSetup;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.quartz.CronScheduleBuilder;
import org.quartz.JobBuilder;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;

import fr.paris.lutece.plugins.scheduler.quartz.job.DaemonEntryJobListener;
import fr.paris.lutece.plugins.scheduler.quartz.job.DaemonJob;
import fr.paris.lutece.plugins.scheduler.quartz.service.JobSchedulerService;
import fr.paris.lutece.plugins.scheduler.quartz.service.TestJobSchedulerServices;
import fr.paris.lutece.portal.service.daemon.DaemonEntry;
import fr.paris.lutece.portal.service.daemon.DaemonThread;

/**
 * Tests the liveness of the daemon scheduler and the count of the ended daemon schedules with Quartz (LUT-36341), with in-memory schedulers. The
 * methods are called on QuartzJobScheduler, not through IDaemonScheduler, so that the tests compile with the cores without LUT-36336.
 */
@EnableWeld
class QuartzJobSchedulerTest
{
    // the constructor of DaemonEntry needs a DaemonThread bean
    @WeldSetup
    WeldInitiator _weld = WeldInitiator.of( DaemonThread.class );

    private static final String CRON_FAR_FUTURE = "0 0 0 1 1 ? 2099";
    private static final String CRON_PAST = "0 0 0 1 1 ? 2000";

    private JobSchedulerService _service;
    private QuartzJobScheduler _scheduler;

    @AfterEach
    void tearDown( )
    {
        if ( _service != null )
        {
            _scheduler.shutdown( );
            TestJobSchedulerServices.stop( _service );
        }
    }

    private void start( boolean bClusterEnabled )
    {
        _service = TestJobSchedulerServices.start( bClusterEnabled );
        _scheduler = new QuartzJobScheduler( _service );
    }

    @Test
    void testAliveBeforeStart( )
    {
        // no daemon scheduled yet: the schedulers are not started
        QuartzJobScheduler scheduler = new QuartzJobScheduler( TestJobSchedulerServices.notStarted( ) );

        assertTrue( scheduler.isCoordinatorAlive( ) );
        assertEquals( 0, scheduler.countEndedSchedules( ) );
    }

    @Test
    void testAliveAfterStart( )
    {
        start( true );
        _scheduler.schedule( newDaemon( "daemon1", CRON_FAR_FUTURE ), 0, null );

        assertTrue( _scheduler.isCoordinatorAlive( ) );
        assertEquals( 0, _scheduler.countEndedSchedules( ) );
    }

    @Test
    void testNotAliveAfterShutdownOutsideApplicationShutdown( ) throws SchedulerException
    {
        start( false );
        _scheduler.schedule( newDaemon( "daemon1", CRON_FAR_FUTURE ), 0, null );

        TestJobSchedulerServices.getLocalScheduler( _service ).shutdown( );

        assertFalse( _scheduler.isCoordinatorAlive( ) );
    }

    @Test
    void testNotAliveInStandby( ) throws SchedulerException
    {
        start( true );
        _scheduler.schedule( newDaemon( "daemon1", CRON_FAR_FUTURE ), 0, null );

        TestJobSchedulerServices.getClusteredScheduler( _service ).standby( );

        assertFalse( _scheduler.isCoordinatorAlive( ) );
    }

    @Test
    void testAliveDuringApplicationShutdown( ) throws SchedulerException
    {
        start( true );
        _scheduler.schedule( newDaemon( "daemon1", CRON_FAR_FUTURE ), 0, null );

        // order of the application shutdown: AppDaemonService.shutdown( ), then the JobSchedulerService shuts the schedulers down
        _scheduler.shutdown( );
        assertTrue( _scheduler.isCoordinatorAlive( ) );
        TestJobSchedulerServices.stop( _service );

        assertTrue( TestJobSchedulerServices.getLocalScheduler( _service ).isShutdown( ) );
        assertTrue( _scheduler.isCoordinatorAlive( ) );
        assertEquals( 0, _scheduler.countEndedSchedules( ) );
    }

    @Test
    void testCountEndedSchedules( ) throws SchedulerException
    {
        start( false );
        DaemonEntry daemon1 = newDaemon( "daemon1", CRON_FAR_FUTURE );
        DaemonEntry daemon2 = newDaemon( "daemon2", CRON_FAR_FUTURE );
        DaemonEntry daemonNeverFires = newDaemon( "daemonNeverFires", CRON_PAST );
        _scheduler.schedule( daemon1, 0, null );
        _scheduler.schedule( daemon2, 0, null );
        assertEquals( 0, _scheduler.countEndedSchedules( ) );

        // refused by Quartz (it would never fire), but shown as running by Lutece
        _scheduler.schedule( daemonNeverFires, 0, null );
        assertEquals( 1, _scheduler.countEndedSchedules( ) );

        // job removed from Quartz behind the back of Lutece
        TestJobSchedulerServices.getLocalScheduler( _service ).deleteJob( new JobKey( "daemon1", Constants.DEFAULT_GROUP ) );
        assertEquals( 2, _scheduler.countEndedSchedules( ) );

        // unscheduled daemons are not counted
        _scheduler.unSchedule( daemonNeverFires );
        _scheduler.unSchedule( daemon1 );
        assertEquals( 0, _scheduler.countEndedSchedules( ) );
        assertTrue( _scheduler.isCoordinatorAlive( ) );
    }

    @Test
    void testClusteredDaemonNotCounted( ) throws SchedulerException
    {
        start( true );
        // clustered by src/test/resources/META-INF/microprofile-config.properties
        DaemonEntry clusteredDaemon = newDaemon( "clusteredDaemon", CRON_FAR_FUTURE );
        _scheduler.schedule( clusteredDaemon, 0, null );
        JobKey key = new JobKey( "clusteredDaemon", Constants.DEFAULT_GROUP );
        assertTrue( TestJobSchedulerServices.getClusteredScheduler( _service ).checkExists( key ) );
        assertFalse( TestJobSchedulerServices.getLocalScheduler( _service ).checkExists( key ) );

        // its trigger disappears from the clustered job store: not counted, the liveness probe never reads the database
        TestJobSchedulerServices.getClusteredScheduler( _service ).deleteJob( key );
        assertEquals( 0, _scheduler.countEndedSchedules( ) );

        // a local daemon whose trigger disappears is still counted
        _scheduler.schedule( newDaemon( "daemon1", CRON_FAR_FUTURE ), 0, null );
        TestJobSchedulerServices.getLocalScheduler( _service ).deleteJob( new JobKey( "daemon1", Constants.DEFAULT_GROUP ) );
        assertEquals( 1, _scheduler.countEndedSchedules( ) );
    }

    @Test
    void testDelayedRunWaitsAndIsNotPiledUp( ) throws SchedulerException
    {
        start( false );
        DaemonEntry daemon = newDaemon( "daemon1", CRON_FAR_FUTURE );
        _scheduler.schedule( daemon, 0, null );
        Scheduler scheduler = TestJobSchedulerServices.getLocalScheduler( _service );
        JobKey key = new JobKey( "daemon1", Constants.DEFAULT_GROUP );
        long lBefore = System.currentTimeMillis( );

        _scheduler.enqueue( daemon, 180, TimeUnit.SECONDS );
        _scheduler.enqueue( daemon, 60, TimeUnit.SECONDS );
        _scheduler.enqueue( daemon, 120, TimeUnit.SECONDS );

        List<? extends Trigger> listTriggers = scheduler.getTriggersOfJob( key );
        assertEquals( 2, listTriggers.size( ), "the schedule and one delayed run" );
        Trigger delayed = listTriggers.stream( ).filter( t -> t.getKey( ).getName( ).endsWith( "_delayed" ) ).findFirst( ).orElseThrow( );
        long lDelay = delayed.getNextFireTime( ).getTime( ) - lBefore;
        assertTrue( lDelay >= 60_000 && lDelay < 120_000, "the earliest one is kept: " + lDelay );
        assertEquals( 0, scheduler.getMetaData( ).getNumberOfJobsExecuted( ) );
        assertEquals( 0, _scheduler.countEndedSchedules( ) );
    }

    @Test
    void testRunAskedByTheDelayedRunItself( ) throws Exception
    {
        start( false );
        JobKey key = new JobKey( "retry", Constants.DEFAULT_GROUP );
        Scheduler scheduler = TestJobSchedulerServices.getLocalScheduler( _service );
        // it needs the daemon to be registered in the core
        scheduler.getListenerManager( ).removeJobListener( DaemonEntryJobListener.class.getName( ) );
        CountDownLatch runs = new CountDownLatch( 3 );
        // as the mail daemon does when the server cannot be reached: each run asks for the next one
        scheduler.setJobFactory( ( bundle, sched ) -> context -> {
            runs.countDown( );
            _service.executeJob( key, 50L );
        } );
        scheduler.scheduleJob( JobBuilder.newJob( DaemonJob.class ).withIdentity( key ).build( ),
                TriggerBuilder.newTrigger( ).withSchedule( CronScheduleBuilder.cronSchedule( CRON_FAR_FUTURE ) ).build( ) );

        _service.executeJob( key, 50L );

        assertTrue( runs.await( 10, TimeUnit.SECONDS ), "the chain of runs goes on, runs missing: " + runs.getCount( ) );
    }

    private static DaemonEntry newDaemon( String strId, String strCron )
    {
        DaemonEntry entry = new DaemonEntry( );
        entry.setId( strId );
        entry.setCron( strCron );
        return entry;
    }
}
