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

import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;

import org.quartz.Scheduler;

/**
 * Creates JobSchedulerService instances with in-memory Quartz schedulers, outside of a CDI container, for the tests of this plugin
 */
public final class TestJobSchedulerServices
{
    private static final AtomicInteger COUNTER = new AtomicInteger( );

    private TestJobSchedulerServices( )
    {
    }

    /**
     * Creates a service and starts its in-memory schedulers
     *
     * @param bClusterEnabled
     *            true to start the "clustered" scheduler too (an in-memory one: the cluster itself is not tested)
     * @return the service
     */
    public static JobSchedulerService start( boolean bClusterEnabled )
    {
        JobSchedulerService service = new JobSchedulerService( bClusterEnabled );
        service.initSchedulers( getRamProperties( "TestLocal" ), getRamProperties( "TestClustered" ) );
        return service;
    }

    /**
     * Creates a service without starting its schedulers
     *
     * @return the service
     */
    public static JobSchedulerService notStarted( )
    {
        return new JobSchedulerService( true );
    }

    /**
     * Stops the service as the application shutdown does
     *
     * @param service
     *            the service
     */
    public static void stop( JobSchedulerService service )
    {
        service.contextDestroyed( null );
    }

    /**
     * @param service
     *            the service
     * @return its local scheduler
     */
    public static Scheduler getLocalScheduler( JobSchedulerService service )
    {
        return service.getLocalScheduler( );
    }

    /**
     * @param service
     *            the service
     * @return its clustered scheduler
     */
    public static Scheduler getClusteredScheduler( JobSchedulerService service )
    {
        return service.getClusteredScheduler( );
    }

    private static Properties getRamProperties( String strName )
    {
        Properties properties = new Properties( );
        properties.setProperty( "org.quartz.scheduler.instanceName", strName + COUNTER.incrementAndGet( ) );
        properties.setProperty( "org.quartz.scheduler.skipUpdateCheck", "true" );
        properties.setProperty( "org.quartz.jobStore.class", "org.quartz.simpl.RAMJobStore" );
        properties.setProperty( "org.quartz.threadPool.threadCount", "1" );
        return properties;
    }
}
