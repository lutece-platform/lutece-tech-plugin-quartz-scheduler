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

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import fr.paris.lutece.plugins.scheduler.quartz.job.JobExecutionResult;
import fr.paris.lutece.portal.service.daemon.AppDaemonService;
import fr.paris.lutece.portal.service.daemon.DaemonEntry;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class DaemonEntryJobService
{
    private Logger _logger = LogManager.getLogger( "lutece.scheduler.quartz" );
    @Inject
    private QuartzCacheService _cacheService;

    @PostConstruct
    void init( )
    {
        try
        {
            _cacheService.initCache( );
        }
        catch( Exception e )
        {
            _logger.warn( "QuartzCacheService not available: {}", e.toString( ) );
        }
    }

    public void jobExecuted( JobExecutionResult result )
    {
        if ( null != _cacheService && _cacheService.isCacheEnable( ) )
        {
            _cacheService.put( result.getId( ), result );
        }
        else
        {
            _logger.debug( "QuartzCacheService disabled, only local instance will be updated" );
            updateDaemonEntry( result );
        }
    }

    public void updateDaemonEntry( JobExecutionResult result )
    {
        DaemonEntry entry = AppDaemonService.getDaemonEntry( result.getId( ) );
        if ( null != entry )
        {
            entry.setLastRunEndDate( result.getLastRunEndDate( ) );
            entry.setLastRunLogs( result.getLastRunLogs( ) );
        }
    }

}
