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
package fr.paris.lutece.plugins.scheduler.quartz.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.quartz.CronScheduleBuilder;
import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.SchedulerException;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.quartz.TriggerKey;

import fr.paris.lutece.plugins.scheduler.quartz.Constants;
import fr.paris.lutece.plugins.scheduler.quartz.job.DaemonJob;

/**
 * Tests the liveness of the Quartz schedulers (LUT-36341), with in-memory schedulers
 */
class JobSchedulerServiceTest
{
    private static final String CRON_FAR_FUTURE = "0 0 0 1 1 ? 2099";

    private JobSchedulerService _service;

    @AfterEach
    void tearDown( )
    {
        if ( _service != null )
        {
            TestJobSchedulerServices.stop( _service );
        }
    }

    @Test
    void testAliveBeforeStart( )
    {
        assertTrue( TestJobSchedulerServices.notStarted( ).isAlive( ) );
    }

    @Test
    void testAliveAfterStart( )
    {
        _service = TestJobSchedulerServices.start( false );

        assertTrue( _service.isAlive( ) );
        assertNull( _service.getClusteredScheduler( ) );
    }

    @Test
    void testAliveAfterStartWithCluster( )
    {
        _service = TestJobSchedulerServices.start( true );

        assertTrue( _service.isAlive( ) );
    }

    @Test
    void testNotAliveWhenLocalShutDown( ) throws SchedulerException
    {
        _service = TestJobSchedulerServices.start( false );

        _service.getLocalScheduler( ).shutdown( );

        assertFalse( _service.isAlive( ) );
    }

    @Test
    void testNotAliveWhenLocalInStandby( ) throws SchedulerException
    {
        _service = TestJobSchedulerServices.start( false );

        _service.getLocalScheduler( ).standby( );
        assertFalse( _service.isAlive( ) );

        _service.getLocalScheduler( ).start( );
        assertTrue( _service.isAlive( ) );
    }

    @Test
    void testNotAliveWhenClusteredShutDown( ) throws SchedulerException
    {
        _service = TestJobSchedulerServices.start( true );

        _service.getClusteredScheduler( ).shutdown( );

        assertFalse( _service.isAlive( ) );
    }

    @Test
    void testNotAliveWhenClusteredInStandby( ) throws SchedulerException
    {
        _service = TestJobSchedulerServices.start( true );

        _service.getClusteredScheduler( ).standby( );

        assertFalse( _service.isAlive( ) );
    }

    @Test
    void testAliveDuringShutdown( ) throws SchedulerException
    {
        _service = TestJobSchedulerServices.start( true );

        TestJobSchedulerServices.stop( _service );

        assertTrue( _service.getLocalScheduler( ).isShutdown( ) );
        assertTrue( _service.getClusteredScheduler( ).isShutdown( ) );
        assertTrue( _service.isAlive( ) );
    }

    @Test
    void testCanFireAgainLocally( ) throws SchedulerException
    {
        _service = TestJobSchedulerServices.start( true );
        TriggerKey local = new TriggerKey( "local_trigger", Constants.DEFAULT_GROUP );
        TriggerKey clustered = new TriggerKey( "clustered_trigger", Constants.DEFAULT_GROUP );
        _service.getLocalScheduler( ).scheduleJob( newJob( "local" ), newTrigger( local ) );
        _service.getClusteredScheduler( ).scheduleJob( newJob( "clustered" ), newTrigger( clustered ) );

        assertTrue( _service.canFireAgainLocally( local ) );
        assertFalse( _service.canFireAgainLocally( new TriggerKey( "unknown_trigger", Constants.DEFAULT_GROUP ) ) );
        // the clustered scheduler (a database in production) is never read
        assertFalse( _service.canFireAgainLocally( clustered ) );

        // a paused trigger can be resumed
        _service.getLocalScheduler( ).pauseTrigger( local );
        assertTrue( _service.canFireAgainLocally( local ) );

        _service.getLocalScheduler( ).unscheduleJob( local );
        assertFalse( _service.canFireAgainLocally( local ) );
    }

    @Test
    void testCanFireAgainLocallyWhenSchedulerShutDown( ) throws SchedulerException
    {
        _service = TestJobSchedulerServices.start( false );

        _service.getLocalScheduler( ).shutdown( );

        // unknown state: told by isAlive, not counted as an ended schedule
        assertTrue( _service.canFireAgainLocally( new TriggerKey( "unknown_trigger", Constants.DEFAULT_GROUP ) ) );
    }

    @Test
    void testIsClusteredJob( )
    {
        JobDetail job = newJob( "clustered" );
        job.getJobDataMap( ).put( Constants.DAEMON_CLUSTERED_JOB_MAP_KEY, "true" );

        _service = TestJobSchedulerServices.start( true );
        assertTrue( _service.isClusteredJob( job ) );
        assertFalse( _service.isClusteredJob( newJob( "local" ) ) );
        TestJobSchedulerServices.stop( _service );

        // cluster not enabled: every job is local
        _service = TestJobSchedulerServices.start( false );
        assertFalse( _service.isClusteredJob( job ) );
    }

    private static JobDetail newJob( String strName )
    {
        return JobBuilder.newJob( DaemonJob.class ).withIdentity( strName, Constants.DEFAULT_GROUP ).build( );
    }

    private static Trigger newTrigger( TriggerKey key )
    {
        return TriggerBuilder.newTrigger( ).withIdentity( key ).withSchedule( CronScheduleBuilder.cronSchedule( CRON_FAR_FUTURE ) ).build( );
    }
}
