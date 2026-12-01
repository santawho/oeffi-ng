/*
 * Copyright the original author or authors.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package de.schildbach.oeffi.tripeval;

import android.annotation.SuppressLint;

import java.io.IOException;
import java.io.OutputStream;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import javax.annotation.Nullable;

import de.schildbach.oeffi.Application;
import de.schildbach.oeffi.R;
import de.schildbach.oeffi.util.Formats;
import de.schildbach.pte.dto.Destination;
import de.schildbach.pte.dto.Line;
import de.schildbach.pte.dto.Location;
import de.schildbach.pte.dto.Point;
import de.schildbach.pte.dto.Position;
import de.schildbach.pte.dto.Product;
import de.schildbach.pte.dto.Stop;
import de.schildbach.pte.dto.PTDate;
import de.schildbach.pte.dto.TransferDetails;
import de.schildbach.pte.dto.Trip;

public class TripRenderer {
    public static final String NO_TIME_LEFT_VALUE = "@@@";
    public static final int TRANSFER_CRITICAL_MINUTES = 3;

    public static class LegContainer {
        public final int legContainerIndex;
        public final int legIndex;
        public @Nullable Trip.Individual individualLeg;
        public @Nullable Trip.Public publicLeg;
        public @Nullable Trip.Public initialLeg;
        public final LegContainer transferFrom;
        public final LegContainer transferTo;
        public final boolean transferCritical;
        public final boolean serviceCancelled;
        public final TransferDetails transferDetails;
        public Point refPoint;
        public Double refBearing;
        public Double refSpeed;
        public Date refTime;
        public int nearestStopIndex;
        public boolean isAtNearestStop;
        public double distanceToNearestStop;
        public double sectionRelation;
        public boolean sectionIsAfterNearestStop; // otherwise is before
        public PTDate plannedTimeAtRefPoint;
        public Trip.Public simulatedPublicLeg;
        private TripGeoUtils.GeoPath geoPath;
        private TripGeoUtils.PointAndDistance[] pointAndDistanceForStops;

        public LegContainer(
                final int legContainerIndex,
                final int legIndex,
                final @Nullable Trip.Public baseLeg) {
            this.legContainerIndex = legContainerIndex;
            this.legIndex = legIndex;
            this.publicLeg = baseLeg;
            this.initialLeg = baseLeg;
            this.individualLeg = null;
            this.transferFrom = null;
            this.transferTo = null;
            this.transferCritical = false;
            this.transferDetails = null;
            this.serviceCancelled = baseLeg != null
                    && (baseLeg.arrivalStop.arrivalCancelled
                    || baseLeg.departureStop.departureCancelled);
        }

        public LegContainer(
                final int legContainerIndex,
                final int legIndex,
                final @Nullable Trip.Individual baseLeg,
                final LegContainer transferFrom, final LegContainer transferTo,
                final boolean transferCritical,
                final TransferDetails transferDetails) {
            this.legContainerIndex = legContainerIndex;
            this.legIndex = legIndex;
            this.individualLeg = baseLeg;
            this.transferFrom = transferFrom;
            this.transferTo = transferTo;
            this.transferCritical = transferCritical;
            this.transferDetails = transferDetails;
            this.publicLeg = null;
            this.initialLeg = null;
            this.serviceCancelled =
                    (transferFrom != null && transferFrom.serviceCancelled)
                    || (transferTo != null && transferTo.serviceCancelled);
        }

        public boolean isTransfer() {
            return initialLeg == null;
        }

        public static Stop getPublicStopByIndex(final Trip.Public leg, final int stopIndex) {
            if (stopIndex < 0 || leg == null)
                return null;

            if (stopIndex == 0)
                return leg.departureStop;

            final int numIntermediates = leg.intermediateStops == null ? 0 : leg.intermediateStops.size();
            if (stopIndex <= numIntermediates)
                return leg.intermediateStops.get(stopIndex - 1);

            if (stopIndex >= numIntermediates + 1)
                return leg.arrivalStop;

            return null;
        }

        public void setCurrentLegState(final Trip.Public updatedLeg) {
            if (initialLeg != null) {
                publicLeg = updatedLeg;
                cachedAllStops = null;
                setRefPoint(refPoint, refBearing, refSpeed, refTime);
            }
        }

        private Stop[] cachedAllStops;

        private Stop[] getAllStops() {
            if (cachedAllStops == null) {
                if (publicLeg == null) {
                    cachedAllStops = new Stop[0];
                } else {
                    final int numIntermediates = publicLeg.intermediateStops == null ? 0 : publicLeg.intermediateStops.size();
                    cachedAllStops = new Stop[2 + numIntermediates];
                    int index = 0;
                    cachedAllStops[index++] = publicLeg.departureStop;
                    if (numIntermediates > 0) {
                        for (final Stop stop : publicLeg.intermediateStops) {
                            if (stop.plannedArrivalTime == null && stop.plannedDepartureTime == null)
                                continue;
                            cachedAllStops[index++] = stop;
                        }
                    }
                    cachedAllStops[index] = publicLeg.arrivalStop;
                }
            }
            return cachedAllStops;
        }

        private void computeCurrentSectionV1(final Stop[] allStops) {
            // first step: nearest stop
            for (int index = 0; index < allStops.length; index++) {
                final Stop stop = allStops[index];
                if (stop.plannedArrivalTime == null && stop.plannedDepartureTime == null)
                    continue;
                final Location location = stop.location;
                final Point locCoord = location.coord;
                if (locCoord == null)
                    continue;
                final float distanceToRef = (float) TripGeoUtils.geoDistanceInMeters(locCoord, refPoint);
                if (distanceToRef > distanceToNearestStop)
                    continue;
                nearestStopIndex = index;
                distanceToNearestStop = distanceToRef;
            }

            if (nearestStopIndex < 0)
                return;

            final float MINIMUM_REQUIRED_DISTANCE = 500;
            final Point nearestStopCoord = allStops[nearestStopIndex].location.coord;
            if (nearestStopCoord == null)
                return;

            // second step: nearest other stop to the nearest stop that is at least 500 meters afar.
            sectionIsAfterNearestStop = false;
            boolean isAfterNearestStop = false;
            double minDist = Float.MAX_VALUE;
            for (int index = 0; index < allStops.length; index++) {
                final Stop stop = allStops[index];
                final Location location = stop.location;
                final Point locCoord = location.coord;
                if (locCoord == null)
                    continue;
                if (index == nearestStopIndex) {
                    isAfterNearestStop = true;
                    continue;
                }
                final double distanceToNearest = TripGeoUtils.geoDistanceInMeters(locCoord, nearestStopCoord);
                if (distanceToNearest < MINIMUM_REQUIRED_DISTANCE)
                    continue;
                final double distanceToRef = TripGeoUtils.geoDistanceInMeters(locCoord, refPoint);
                if (distanceToRef > minDist)
                    continue;
                minDist = distanceToRef;
                final double stationRadiusInMeters =
                        getStationRadiusProviderForProduct(publicLeg.line.product)
                                .getStationRadiusInMeters();
                isAtNearestStop = distanceToNearestStop < stationRadiusInMeters;
                sectionIsAfterNearestStop = isAfterNearestStop;
                if (sectionIsAfterNearestStop) {
                    sectionRelation = distanceToNearestStop / distanceToNearest;
                } else {
                    sectionRelation = (distanceToNearest - distanceToNearestStop) / distanceToNearest;
                }
            }
        }

        private void computeCurrentSectionV2(final Stop[] allStops) {
            final double stationRadiusInMeters =
                    getStationRadiusProviderForProduct(publicLeg.line.product)
                            .getStationRadiusInMeters();

            int bestForwardAtStationIndex = -1;
            double bestForwardAtStationDistance = Double.MAX_VALUE;
            int bestReverseAtStationIndex = -1;
            double bestReverseAtStationDistance = Double.MAX_VALUE;
            int bestForwardEndIndex = -1;
            double bestForwardDistanceToLine = Double.MAX_VALUE;
            TripGeoUtils.PointAndDistance bestForwardPointAndDistance = null;
            int bestReverseEndIndex = -1;
            double bestReverseDistanceToLine = Double.MAX_VALUE;
            TripGeoUtils.PointAndDistance bestReversePointAndDistance = null;

            int startIndex = -1;
            Point startPoint = null;
            double refStartDistance = Double.MAX_VALUE;
            for (int endIndex = 0; endIndex < allStops.length; ++endIndex) {
                final Stop endStop = allStops[endIndex];
                final Point endPoint = endStop.location.coord;
                if (endPoint == null) {
                    continue;
                }
                if (startPoint == null) {
                    startIndex = endIndex;
                    startPoint = endPoint;
                    refStartDistance = TripGeoUtils.geoDistanceInMeters(refPoint, startPoint);
                    continue;
                }
                final double sectionBearing = TripGeoUtils.getBearing(startPoint, endPoint);
                final boolean isGoingOpposite = refBearing != null && TripGeoUtils.isReverseBearing(refBearing, sectionBearing);
                final double refEndDistance = TripGeoUtils.geoDistanceInMeters(refPoint, endPoint);
                final TripGeoUtils.PointAndDistance closestPoint =
                        TripGeoUtils.findClosestPointOnLine(refPoint, startPoint, endPoint, true);
                final double distanceToLine = closestPoint.distanceInMeters;
                if (isGoingOpposite) {
                    if (refStartDistance < stationRadiusInMeters && refStartDistance < bestReverseAtStationDistance) {
                        bestReverseAtStationIndex = startIndex;
                        bestReverseAtStationDistance = refStartDistance;
                    }
                    if (refEndDistance < stationRadiusInMeters && refEndDistance < bestReverseAtStationDistance) {
                        bestReverseAtStationIndex = endIndex;
                        bestReverseAtStationDistance = refEndDistance;
                    }
                    if (distanceToLine < bestReverseDistanceToLine) {
                        bestReverseEndIndex = endIndex;
                        bestReverseDistanceToLine = distanceToLine;
                        bestReversePointAndDistance = closestPoint;
                    }
                } else {
                    if (refStartDistance < stationRadiusInMeters && refStartDistance < bestForwardAtStationDistance) {
                        bestForwardAtStationIndex = startIndex;
                        bestForwardAtStationDistance = refStartDistance;
                    }
                    if (refEndDistance < stationRadiusInMeters && refEndDistance < bestForwardAtStationDistance) {
                        bestForwardAtStationIndex = endIndex;
                        bestForwardAtStationDistance = refEndDistance;
                    }
                    if (distanceToLine < bestForwardDistanceToLine) {
                        bestForwardEndIndex = endIndex;
                        bestForwardDistanceToLine = distanceToLine;
                        bestForwardPointAndDistance = closestPoint;
                    }
                }
                startIndex = endIndex;
                startPoint = endPoint;
                refStartDistance = Double.MAX_VALUE;
            }

            if (bestForwardAtStationIndex >= 0) {
                // we are just next to one of the stations
                // while going in same direction as the device is traveling
                // assume we are waiting there for departure
                isAtNearestStop = true;
                nearestStopIndex = bestForwardAtStationIndex;
                distanceToNearestStop = bestForwardAtStationDistance;
                sectionIsAfterNearestStop = bestForwardAtStationIndex < bestForwardEndIndex || bestForwardAtStationIndex == 0;
                sectionRelation = sectionIsAfterNearestStop ? 0.0 : 1.0;
            } else if (bestReverseAtStationIndex >= 0) {
                // but we are just next to one of the stations
                // while going in the opposite direction as the device is traveling
                // assume we are waiting there for departure
                isAtNearestStop = true;
                nearestStopIndex = bestReverseAtStationIndex;
                distanceToNearestStop = bestReverseAtStationDistance;
                sectionIsAfterNearestStop = bestReverseAtStationIndex < bestReverseEndIndex || bestReverseAtStationIndex == 0;
                sectionRelation = sectionIsAfterNearestStop ? 0.0 : 1.0;
            } else {
                // we have a section going in either same or opposite direction as the device is traveling
                isAtNearestStop = false;

                final boolean useBestForward;
                if (bestForwardEndIndex >= 0) {
                    if (bestReverseEndIndex < 0) {
                        useBestForward = true;
                    } else {
                        useBestForward = bestForwardDistanceToLine / bestReverseDistanceToLine < 2.0;
                    }
                } else {
                    useBestForward = false;
                }

                final int bestEndIndex;
                final TripGeoUtils.PointAndDistance bestPointAndDistance;
                if (useBestForward) {
                    bestEndIndex = bestForwardEndIndex;
                    bestPointAndDistance = bestForwardPointAndDistance;
                } else {
                    bestEndIndex = bestReverseEndIndex;
                    bestPointAndDistance = bestReversePointAndDistance;
                }

                sectionRelation = bestPointAndDistance.relativePosition;
                sectionIsAfterNearestStop = sectionRelation < 0.5;
                nearestStopIndex = sectionIsAfterNearestStop ? bestEndIndex - 1 : bestEndIndex;

                final Point nearestStopCoord = allStops[nearestStopIndex].location.coord;
                distanceToNearestStop = TripGeoUtils.geoDistanceInMeters(refPoint, nearestStopCoord);
            }
        }

        private void computeCurrentSectionV3(final Stop[] allStops) {
            final TripGeoUtils.GeoPath geoPath = getGeoPath();
            final TripGeoUtils.PointAndDistance closestPointToRef = geoPath.findClosestPoint(refPoint, refBearing);

            int bestIndex = -1;
            double bestDistance = Double.MAX_VALUE;
            TripGeoUtils.PointAndDistance bestPoint = null;
            for (int stopIndex = 0; stopIndex < allStops.length; ++stopIndex) {
                final TripGeoUtils.PointAndDistance stopPoint = getPointAndDistanceForStopIndex(stopIndex);
                final double distanceToStop = Math.abs(geoPath.geoDistanceOnPathInMeters(closestPointToRef, stopPoint));
                if (distanceToStop < bestDistance) {
                    bestDistance = distanceToStop;
                    bestIndex = stopIndex;
                    bestPoint = stopPoint;
                }
            }

            if (bestPoint == null)
                return;

            nearestStopIndex = bestIndex;
            distanceToNearestStop = bestDistance;
            isAtNearestStop = distanceToNearestStop <
                    getStationRadiusProviderForProduct(publicLeg.line.product).getStationRadiusInMeters();

            if (closestPointToRef.pointAfterIndex <= bestPoint.pointBeforeIndex)
                sectionIsAfterNearestStop = false;
            else if (closestPointToRef.pointBeforeIndex >= bestPoint.pointAfterIndex)
                sectionIsAfterNearestStop = true;
            else
                sectionIsAfterNearestStop = closestPointToRef.relativePosition > bestPoint.relativePosition;

            if (sectionIsAfterNearestStop) {
                final int nextIndex = bestIndex + 1;
                if (nextIndex >= allStops.length) {
                    // after the end of leg
                    sectionIsAfterNearestStop = false;
                    sectionRelation = 1.0d;
                } else {
                    final TripGeoUtils.PointAndDistance nextPoint = getPointAndDistanceForStopIndex(nextIndex);
                    final double sectionLength = geoPath.geoDistanceOnPathOnlyInMeters(bestPoint, nextPoint);
                    final double sectionConsumed = geoPath.geoDistanceOnPathOnlyInMeters(bestPoint, closestPointToRef);
                    sectionRelation = sectionConsumed / sectionLength;
                }
            } else {
                final int prevIndex = bestIndex - 1;
                if (prevIndex < 0) {
                    // before the start of leg
                    sectionIsAfterNearestStop = true;
                    sectionRelation = 0.0d;
                } else {
                    final TripGeoUtils.PointAndDistance prevStop = getPointAndDistanceForStopIndex(prevIndex);
                    final double sectionLength = geoPath.geoDistanceOnPathOnlyInMeters(prevStop, bestPoint);
                    final double sectionConsumed = geoPath.geoDistanceOnPathOnlyInMeters(prevStop, closestPointToRef);
                    sectionRelation = sectionConsumed / sectionLength;
                }
            }
        }

        private void setRefPoint(
                final Point refPoint,
                final Double refBearing,
                final Double refSpeed,
                final Date refTime) {
            this.refPoint = refPoint;
            this.refBearing = refBearing;
            this.refSpeed = refSpeed;
            this.refTime = refTime;
            nearestStopIndex = -1;
//            sectionOppositeStop = null;
            distanceToNearestStop = Float.MAX_VALUE;
            sectionRelation = 0;
            simulatedPublicLeg = null;
            if (publicLeg == null)
                return;
            if (refPoint == null)
                return;

            final Stop[] allStops = getAllStops();
            // computeCurrentSectionV1(allStops);
            if (publicLeg.getPath() != null) {
                computeCurrentSectionV3(allStops);
            } else {
                computeCurrentSectionV2(allStops);
            }
            buildSimulatedLeg(allStops);
        }

        private void buildSimulatedLeg(final Stop[] allStops) {
            if (nearestStopIndex < 0)
                return;

            final Stop beginStop, endStop;
            if (sectionIsAfterNearestStop) {
                beginStop = allStops[nearestStopIndex];
                endStop = allStops[nearestStopIndex + 1];
            } else {
                beginStop = allStops[nearestStopIndex - 1];
                endStop = allStops[nearestStopIndex];
            }
            final PTDate beginDate = beginStop.plannedDepartureTime != null ? beginStop.plannedDepartureTime : beginStop.plannedArrivalTime;
            final PTDate endDate = endStop.plannedArrivalTime != null ? endStop.plannedArrivalTime : endStop.plannedDepartureTime;
            final long delayAtRefPoint;
            if (beginDate == null && endDate == null) {
                delayAtRefPoint = 0;
            } else {
                if (sectionRelation <= 0.0 || endDate == null) {
                    plannedTimeAtRefPoint = beginDate;
                } else if (sectionRelation >= 1.0 || beginDate == null) {
                    plannedTimeAtRefPoint = endDate;
                } else {
                    final long beginTime = beginDate.getTime();
                    final long endTime = endDate.getTime();
                    plannedTimeAtRefPoint = new PTDate(
                            new Date(beginTime + (long) (sectionRelation * (float) (endTime - beginTime))),
                            beginDate.getOffset());
                }
                delayAtRefPoint = refTime.getTime() - plannedTimeAtRefPoint.getTime();
            }

            long currentDelay = delayAtRefPoint;
            final DepartureDelayEstimator stopDepartureDelayEstimator = getStopDepartureDelayEstimatorForProduct(publicLeg.line.product);
            Stop departureStop = publicLeg.departureStop;
            boolean afterBeginStop = false;
            if (departureStop == beginStop) {
                afterBeginStop = true;
                final PTDate departureStopPlannedDepartureTime = departureStop.plannedDepartureTime;
                departureStop = new Stop(
                        departureStop.location,
                        departureStop.plannedArrivalTime, departureStop.predictedArrivalTime,
                        departureStop.isPredictedArrivalTimeMissing,
                        departureStop.plannedArrivalPosition, departureStop.predictedArrivalPosition,
                        departureStop.arrivalCancelled,
                        departureStopPlannedDepartureTime,
                        new PTDate(
                                departureStopPlannedDepartureTime.getTime() + currentDelay,
                                departureStopPlannedDepartureTime.getOffset()),
                        false,
                        departureStop.plannedDeparturePosition, departureStop.predictedDeparturePosition,
                        departureStop.departureCancelled);
            }
            Stop arrivalStop = publicLeg.arrivalStop;
            List<Stop> intermediateStops = publicLeg.intermediateStops;
            if (arrivalStop != endStop && intermediateStops != null) {
                intermediateStops = new ArrayList<>();
                for (final Stop stop : publicLeg.intermediateStops) {
                    PTDate predictedArrivalTime = stop.predictedArrivalTime;
                    PTDate predictedDepartureTime = stop.predictedDepartureTime;
                    final PTDate plannedArrivalTime = stop.plannedArrivalTime;
                    final PTDate plannedDepartureTime = stop.plannedDepartureTime;
                    if (afterBeginStop) {
                        if (plannedArrivalTime != null) {
                            predictedArrivalTime = new PTDate(plannedArrivalTime.getTime() + currentDelay, plannedArrivalTime.getOffset());
                            if (plannedDepartureTime != null) {
                                currentDelay = stopDepartureDelayEstimator.getDepartureDelay(
                                        plannedArrivalTime.getTime(),
                                        plannedDepartureTime.getTime(),
                                        currentDelay);
                                predictedDepartureTime = new PTDate(plannedDepartureTime.getTime() + currentDelay, plannedDepartureTime.getOffset());
                            }
                        }
                    }
                    intermediateStops.add(new Stop(
                            stop.location,
                            plannedArrivalTime,
                            predictedArrivalTime,
                            false,
                            stop.plannedArrivalPosition, stop.predictedArrivalPosition,
                            stop.arrivalCancelled,
                            plannedDepartureTime,
                            predictedDepartureTime,
                            false,
                            stop.plannedDeparturePosition, stop.predictedDeparturePosition,
                            stop.departureCancelled));
                    if (stop == beginStop)
                        afterBeginStop = true;
                }
            }
            final PTDate arrivalStopPlannedArrivalTime = arrivalStop.plannedArrivalTime;
            arrivalStop = new Stop(
                    arrivalStop.location,
                    arrivalStopPlannedArrivalTime,
                    new PTDate(arrivalStopPlannedArrivalTime.getTime() + currentDelay, arrivalStopPlannedArrivalTime.getOffset()),
                    false,
                    arrivalStop.plannedArrivalPosition, arrivalStop.predictedArrivalPosition,
                    arrivalStop.arrivalCancelled,
                    arrivalStop.plannedDepartureTime, arrivalStop.predictedDepartureTime,
                    arrivalStop.isPredictedDepartureTimeMissing,
                    arrivalStop.plannedDeparturePosition, arrivalStop.predictedDeparturePosition,
                    arrivalStop.departureCancelled);

            simulatedPublicLeg = new Trip.Public(
                    publicLeg.line,
                    publicLeg.destination,
                    departureStop,
                    arrivalStop,
                    intermediateStops,
                    publicLeg.message,
                    publicLeg.journeyRef,
                    refTime);
            simulatedPublicLeg.setPath(publicLeg.getPath());
        }

        public TripGeoUtils.GeoPath getGeoPath() {
            if (geoPath == null && publicLeg != null) {
                this.geoPath = new TripGeoUtils.GeoPath(publicLeg, false);
            }
            return geoPath;
        }

        public TripGeoUtils.PointAndDistance getPointAndDistanceForStopIndex(final int aStopIndex) {
            if (publicLeg == null)
                return null;
            if (pointAndDistanceForStops == null) {
                final int numIntermediates = publicLeg.intermediateStops == null ? 0 : publicLeg.intermediateStops.size();
                pointAndDistanceForStops = new TripGeoUtils.PointAndDistance[2 + numIntermediates];
            }
            if (aStopIndex < 0)
                return null;
            final int stopIndex = Math.min(aStopIndex, pointAndDistanceForStops.length - 1);
            TripGeoUtils.PointAndDistance pointAndDistance = pointAndDistanceForStops[stopIndex];
            if (pointAndDistance == null) {
                final Stop stop = getPublicStopByIndex(publicLeg, stopIndex);
                pointAndDistance = getGeoPath().findClosestPoint(stop.location.coord, null);
                pointAndDistanceForStops[stopIndex] = pointAndDistance;
            }
            return pointAndDistance;
        }

        public double geoDistanceOnPathInMeters(final Point point, final Double bearing, final int stopIndex) {
            final TripGeoUtils.GeoPath geoPath = getGeoPath();
            if (geoPath == null)
                return 0.0d;
            return geoPath.geoDistanceOnPathInMeters(point, getPointAndDistanceForStopIndex(stopIndex), bearing);
        }

        public void writeGpx(
                final OutputStream outputStream,
                final Point deviceCoord, final Double deviceBearing) throws IOException {
            geoPath.writeGpx(
                    outputStream,
                    publicLeg,
                    pointAndDistanceForStops,
                    deviceCoord, deviceBearing);
        }
    }

    public static class LegKey {
        private final String key;
        public LegKey(final Trip.Leg leg) {
            key = leg.departure.id + "/" + leg.arrival.id;
        }

        @Override
        public boolean equals(final Object other) {
            if (this == other) return true;
            if (!(other instanceof LegKey)) return false;
            final LegKey legKey = (LegKey) other;
            return Objects.equals(key, legKey.key);
        }

        @Override
        public int hashCode() {
            return Objects.hashCode(key);
        }
    };

    public static class NotificationData implements Serializable {
        private static final long serialVersionUID = -699098832883209694L;

        private static int idc;
        public final int id;

        public NotificationData() {
            this.id = ++idc;
            currentLegCIndex = -1;
            publicArrivalLegIndex = -1;
            publicDepartureLegIndex = -1;
        }

        public long refreshedAt;
        public long refreshForcedAt;
        public long refreshNotificationRequiredAt;
        public long refreshTripRequiredAt;
        public int currentLegCIndex;
        public boolean isTransfer;
        public Date eventTime;
        public int publicArrivalLegIndex;
        public int publicDepartureLegIndex;
        public Date plannedEventTime;
        public Position departurePosition;
        public Position plannedDeparturePosition;
        public long leftTimeReminded;
        public boolean servicesCancelled;
        public boolean nextTransferCritical;
        public String transfersCritical;
        public long playedTravelAlarmId;
    }

    public final Trip trip;
    public final boolean isJourney;

    public List<LegContainer> legs = new ArrayList<>();
    public LegContainer currentLeg;
    public static final int LEG_EXPAND_STATE_STOPS = 1;
    public static final int LEG_EXPAND_STATE_MESSAGES = 2;
    public final Map<LegKey, Integer> legExpandStates;
    public LegContainer nearestPublicLeg;
    public NotificationData notificationData;
    public Point refPoint;
    public Double refBearing;
    public Double refSpeed;
    public Date refTime;
    public boolean futureTransferCritical;
    public boolean servicesCancelled;
    private Boolean feasible;

    public TripRenderer(
            final TripRenderer previous,
            final Trip trip, final boolean isJourney,
            final Date now) {
        this.trip = trip;
        this.isJourney = isJourney;
        this.legExpandStates = previous != null ? previous.legExpandStates : new HashMap<>();
        setupFromTrip(trip);
        evaluateByTime(now);
    }

    public void setRefPoint(
            final Point refPoint,
            final Double refBearing,
            final double refSpeed,
            final Date refTime) {
        this.refPoint = refPoint;
        this.refBearing = refBearing;
        this.refSpeed = refSpeed;
        this.refTime = refTime;
        nearestPublicLeg = null;
        double minDistance = Float.MAX_VALUE;
        for (final LegContainer leg : legs) {
            leg.setRefPoint(refPoint, refBearing, refSpeed, refTime);
            if (leg.nearestStopIndex >= 0 && leg.distanceToNearestStop < minDistance) {
                nearestPublicLeg = leg;
                minDistance = leg.distanceToNearestStop;
            }
        }
    }

    public boolean isFeasible() {
        if (feasible == null) {
            feasible = trip.isTravelable();
        }
        return feasible;
    }

    private static boolean isTransferCritical(
            final Trip.Individual individualLeg,
            final LegContainer transferFrom,
            final LegContainer transferTo) {
        if (transferFrom == null || transferTo == null)
            return false;
        final Stop arrivalStop = transferFrom.publicLeg.arrivalStop;
        final Stop departureStop = transferTo.publicLeg.departureStop;
        final PTDate arrTime = arrivalStop.getArrivalTime();
        final PTDate depTime = departureStop.getDepartureTime();
        final int leftMins = (int) ((depTime.getTime() - arrTime.getTime()) / 60000 - 1);
        final int walkMins = individualLeg != null ? individualLeg.min : 0;
        return leftMins - walkMins < TRANSFER_CRITICAL_MINUTES;
    }

    private void setupFromTrip(final Trip trip) {
        LegContainer prevC = null;
        int transferDetailsIndex = -1;
        final TransferDetails[] transferDetails = trip.transferDetails;
        for (int iLeg = 0; iLeg < trip.legs.size(); ++iLeg) {
            final Trip.Leg leg = trip.legs.get(iLeg);
            final Trip.Leg prevLeg = (iLeg > 0) ? trip.legs.get(iLeg - 1) : null;
            final int iNext = iLeg + 1;
            final Trip.Leg nextLeg = (iNext < trip.legs.size()) ? trip.legs.get(iNext) : null;

            if (leg instanceof Trip.Individual) {
                final Trip.Individual individualLeg = (Trip.Individual) leg;
                final LegContainer transferFrom = (prevLeg instanceof Trip.Public) ? prevC : null;
                final LegContainer transferTo = (nextLeg instanceof Trip.Public)
                        ? new LegContainer(legs.size() + 1, iNext, (Trip.Public) nextLeg)
                        : null;
                legs.add(new LegContainer(
                        legs.size(), iLeg, individualLeg,
                        transferFrom, transferTo,
                        isTransferCritical(individualLeg, transferFrom, transferTo),
                        transferDetails != null
                                && transferDetailsIndex >= 0
                                && transferDetailsIndex < transferDetails.length
                                ? transferDetails[transferDetailsIndex] : null));
                if (transferTo != null) {
                    // setupPath(nextLeg);
                    legs.add(transferTo);
                    ++iLeg;
                    ++transferDetailsIndex;

                    if (isJourney) {
                        legExpandStates.put(new LegKey(nextLeg), TripRenderer.LEG_EXPAND_STATE_STOPS | TripRenderer.LEG_EXPAND_STATE_MESSAGES);
                    }
                }
                prevC = transferTo;
            } else if (leg instanceof Trip.Public) {
                final Trip.Public publicLeg = (Trip.Public) leg;
                final LegContainer newC = new LegContainer(legs.size() + 1, iLeg, publicLeg);
                if (prevC != null || iLeg == 0) {
                    legs.add(new LegContainer(
                            legs.size(), -1, null,
                            prevC, newC,
                            isTransferCritical(null, prevC, newC),
                            transferDetails != null
                                    && transferDetailsIndex >= 0
                                    && transferDetailsIndex < transferDetails.length
                                    ? transferDetails[transferDetailsIndex] : null));
                }
                legs.add(newC);
                prevC = newC;
                ++transferDetailsIndex;

                if (isJourney) {
                    legExpandStates.put(new LegKey(leg), TripRenderer.LEG_EXPAND_STATE_STOPS | TripRenderer.LEG_EXPAND_STATE_MESSAGES);
                }
            }

            // setupPath(leg);
        }
    }

    public void evaluateByTime(final Date now) {
        notificationData = new NotificationData();
        futureTransferCritical = false;
        servicesCancelled = false;
        setNextEventClock(now);
        boolean isCurrentOrFuture = false;
        int isCurrent = 1;
        TripRenderer.LegContainer lastPublicLegC = null;
        for (int iLeg = 0; iLeg < legs.size(); ++iLeg) {
            final TripRenderer.LegContainer legC = legs.get(iLeg);
            if (legC.publicLeg != null) {
                final int iWalk = iLeg + 1;
                final TripRenderer.LegContainer walkLegC = (iWalk < legs.size()) ? legs.get(iWalk) : null;
                final int iNext = iLeg + 2;
                final TripRenderer.LegContainer nextLegC = (iNext < legs.size()) ? legs.get(iNext) : null;
                isCurrent = updatePublicLeg(legC, walkLegC, nextLegC, now);
                servicesCancelled |= legC.serviceCancelled;
                lastPublicLegC = legC;
            } else {
                isCurrent = updateIndividualLeg(legC, iLeg == 0, now);
                lastPublicLegC = null;
            }
            if (isCurrent == 0) {
                currentLeg = legC;
                notificationData.currentLegCIndex = iLeg;
                isCurrentOrFuture = true;
            }
            if (isCurrentOrFuture && legC.transferCritical)
                futureTransferCritical = true;
        }
        if (currentLeg == null && isCurrent < 0) {
            // time now is after last leg
            notificationData.publicArrivalLegIndex = lastPublicLegC == null ? -1 : lastPublicLegC.legIndex;
        }
        final char[] legsCriticality = new char[legs.size()];
        for (int iLeg = 0; iLeg < legs.size(); ++iLeg) {
            final TripRenderer.LegContainer legC = legs.get(iLeg);
            legsCriticality[iLeg] = legC.transferCritical ? '*' : '-';
        }
        notificationData.transfersCritical = new String(legsCriticality);
        notificationData.servicesCancelled = servicesCancelled;
    }

    private int updatePublicLeg(
            final TripRenderer.LegContainer legC,
            final TripRenderer.LegContainer walkLegC,
            final TripRenderer.LegContainer nextLegC,
            final Date now) {
        final Trip.Public leg = legC.publicLeg;
        final Stop departureStop = leg.departureStop;
        final Stop arrivalStop = leg.arrivalStop;
        final PTDate beginTime = departureStop.getDepartureTime();
        final PTDate plannedBeginTime = departureStop.plannedDepartureTime;
        final PTDate endTime = arrivalStop.getArrivalTime();
        final boolean delayMissing = arrivalStop.isPredictedArrivalTimeMissing;
        final PTDate plannedEndTime = arrivalStop.plannedArrivalTime;
        if (now.before(beginTime)) {
            // leg is in the future
            return 1;
        } else if (now.after(endTime)) {
            // leg is in the past
            return -1;
        }

        final Trip.Public simulatedLeg = legC.simulatedPublicLeg;
        final Location simulatedArrivalLocation;
        final Date simulatedArrivalTime;
        if (simulatedLeg != null) {
            final Stop simulatedArrivalStop = simulatedLeg.arrivalStop;
            simulatedArrivalLocation = simulatedArrivalStop.location;
            simulatedArrivalTime = simulatedArrivalStop.getArrivalTime();
        } else {
            simulatedArrivalLocation = null;
            simulatedArrivalTime = null;
        }

        // leg is now
        setNextEventType(true, false);
        setPrevEventLatestTime(beginTime, plannedBeginTime);
        final boolean eventIsNow = setNextEventTimeLeft(now, endTime, delayMissing, plannedEndTime, 0);
        final String targetName = Formats.fullLocationNameIfDifferentPlace(arrivalStop.location, departureStop.location);
        setNextEventTarget(targetName);
        final Trip.Public nextPublicLeg = (nextLegC != null) ? nextLegC.publicLeg : null;
        final Stop nextDepartureStop = (nextPublicLeg != null) ? nextPublicLeg.departureStop : null;
        final String depName = (nextDepartureStop == null) ? null
                : (walkLegC != null && (walkLegC.individualLeg == null || walkLegC.individualLeg.type == Trip.Individual.Type.WALK))
                ? nextDepartureStop.location.name
                : Formats.fullLocationName(nextDepartureStop.location);
        final boolean depChanged = depName != null && !depName.equals(targetName);
        setNextEventDeparture(depChanged ? depName : null);
        final Position arrPos = arrivalStop.getArrivalPosition();
        final Position depPos = (nextPublicLeg != null) ? nextPublicLeg.getDeparturePosition() : null;
        final Position plannedDepPos = (nextPublicLeg != null) ? nextDepartureStop.plannedDeparturePosition : null;
        setNextEventPositions(
                arrivalStop, arrPos, arrPos != null && !arrPos.equals(arrivalStop.plannedArrivalPosition),
                nextDepartureStop, depPos, depPos != null && !depPos.equals(plannedDepPos),
                simulatedArrivalLocation, simulatedArrivalTime, legC);
        setNextEventTransport(nextPublicLeg);
        setNextEventTransferTimes(walkLegC, false, now);
        setNextEventActions(
                nextLegC != null
                        ? (eventIsNow
                            ? R.string.navigation_next_event_action_ride_now
                            : R.string.navigation_next_event_action_ride)
                        : (eventIsNow
                            ? R.string.navigation_next_event_action_arrival_now
                            : R.string.navigation_next_event_action_arrival),
                    walkLegC == null ? 0
                        : nextLegC == null ? R.string.navigation_next_event_action_next_final_transfer
                        : depChanged ? R.string.navigation_next_event_action_next_transfer
                        : R.string.navigation_next_event_action_next_interchange
        );

        // if (nextPublicLeg != null)
        //     setNextPublicLegDuration(nextPublicLeg.getDepartureTime(), nextPublicLeg.getArrivalTime());

        notificationData.publicArrivalLegIndex = legC.legIndex;
        notificationData.publicDepartureLegIndex = nextPublicLeg != null ? nextLegC.legIndex: -1;
        notificationData.isTransfer = false;
        notificationData.eventTime = endTime;
        notificationData.plannedEventTime = plannedEndTime;
        notificationData.departurePosition = depPos;
        notificationData.plannedDeparturePosition = plannedDepPos;
        notificationData.nextTransferCritical = nextEventTransferLeftTimeCritical;
        return 0;
    }

    private int updateIndividualLeg(
            final TripRenderer.LegContainer legC,
            final boolean isInitialIndividual,
            final Date now) {
        final Trip.Individual leg = legC.individualLeg;
        final LegContainer transferToC = legC.transferTo;
        final Trip.Public nextPublicLeg = transferToC != null ? transferToC.publicLeg : null;
        final Stop transferFrom = legC.transferFrom != null ? legC.transferFrom.publicLeg.arrivalStop : null;
        final Stop transferTo;
        final Location simulatedArrivalLocation;
        if (nextPublicLeg != null) {
            transferTo = nextPublicLeg.departureStop;
            final Trip.Public simulatedLeg = transferToC.simulatedPublicLeg;
            simulatedArrivalLocation = simulatedLeg == null ? null : simulatedLeg.departureStop.location;
        } else {
            transferTo = null;
            simulatedArrivalLocation = null;
        }
        final PTDate beginTime = transferFrom != null ? transferFrom.getArrivalTime() : leg == null ? null : leg.departureTime;
        final PTDate plannedBeginTime = transferFrom != null ? transferFrom.plannedArrivalTime : leg == null ? null : leg.departureTime;
        final PTDate endTime = transferTo != null ? transferTo.getDepartureTime() : leg == null ? null : leg.arrivalTime;
        final boolean delayMissing = transferTo != null && transferTo.isPredictedDepartureTimeMissing;
        final PTDate plannedEndTime = transferTo != null ? transferTo.plannedDepartureTime : leg == null ? null : leg.arrivalTime;
        if (transferFrom != null && beginTime != null && now.before(beginTime)) {
            // leg is in the future
            return 1;
        } else if (endTime != null && now.after(endTime)) {
            // leg is in the past
            return -1;
        }

        // leg is now
        setNextEventType(false, isInitialIndividual);
        if (transferFrom != null)
            setPrevEventLatestTime(beginTime, plannedBeginTime);
        final boolean eventIsNow = setNextEventTimeLeft(now, endTime, delayMissing, transferTo != null ? plannedEndTime : null, leg != null ? leg.min : 0);
        final Location targetLocation = transferTo != null ? transferTo.location : leg != null ? leg.arrival : null;
        final String targetName = (targetLocation == null) ? null
                : (leg != null && leg.type == Trip.Individual.Type.WALK)
                ? targetLocation.name
                : Formats.fullLocationName(targetLocation);
        setNextEventTarget(targetName);
        final String arrName = (transferFrom != null) ? Formats.fullLocationName(transferFrom.location) : null;
        final boolean depChanged = arrName != null && !arrName.equals(targetName);
        setNextEventDeparture(null);
        final Position arrPos = transferFrom != null ? transferFrom.getArrivalPosition() : null;
        final Position plannedArrPos = transferFrom != null ? transferFrom.plannedArrivalPosition : null;
        final Position depPos = transferTo != null ? transferTo.getDeparturePosition() : null;
        final Position plannedDepPos = transferTo != null ? transferTo.plannedDeparturePosition : null;
        setNextEventPositions(
                transferFrom, arrPos, arrPos != null && !arrPos.equals(plannedArrPos),
                transferTo, depPos, depPos != null && !depPos.equals(plannedDepPos),
                simulatedArrivalLocation, null, null);
        setNextEventTransport(nextPublicLeg);
        setNextEventTransferTimes(legC, true, now);
        setNextEventActions(transferTo == null ? (eventIsNow
                                    ? R.string.navigation_next_event_action_final_transfer_now
                                    : R.string.navigation_next_event_action_final_transfer)
                        : transferFrom == null ? (eventIsNow
                                    ? R.string.navigation_next_event_action_departure_now
                                    : R.string.navigation_next_event_action_departure)
                        : depChanged ? (eventIsNow
                                    ? R.string.navigation_next_event_action_transfer_now
                                    : R.string.navigation_next_event_action_transfer)
                        : (eventIsNow
                                    ? R.string.navigation_next_event_action_interchange_now
                                    : R.string.navigation_next_event_action_interchange),
                0);

         if (nextPublicLeg != null)
             setNextPublicLegDuration(nextPublicLeg.getDepartureTime(), nextPublicLeg.getArrivalTime());

        notificationData.publicArrivalLegIndex = legC.transferFrom != null ? legC.transferFrom.legIndex : -1;
        notificationData.publicDepartureLegIndex = transferToC != null ? transferToC.legIndex : -1;
        notificationData.isTransfer = true;
        notificationData.eventTime = endTime;
        notificationData.plannedEventTime = plannedEndTime;
        notificationData.departurePosition = depPos;
        notificationData.plannedDeparturePosition = plannedDepPos;
        notificationData.nextTransferCritical = nextEventTransferLeftTimeCritical;
        return 0;
    }

    public boolean nextEventTypeIsPublic;
    public boolean nextEventIsInitialIndividual;

    private void setNextEventType(final boolean isPublic, final boolean isInitialIndividual) {
        nextEventTypeIsPublic = isPublic;
        nextEventIsInitialIndividual = isInitialIndividual;
    }

    public Date nextEventClock;

    private void setNextEventClock(final Date time) {
        nextEventClock = time;
    }

    public int nextEventCurrentStringId;
    public int nextEventNextStringId;

    private void setNextEventActions(final int currentId, final int nextId) {
        nextEventCurrentStringId = currentId;
        nextEventNextStringId = nextId;
    }

    public Date prevEventLatestTime;
    public Date nextEventEarliestTime;
    public Date nextEventEstimatedTime;
    public long nextEventTimeLeftMs;
    public String nextEventTimeLeftValue;
    public String nextEventTimeLeftUnit;
    public String nextEventTimeLeftChronometerFormat;
    public boolean nextEventTimeLeftCritical;
    public boolean nextEventTimeHourglassVisible;
    public String nextEventTimeLeftExplainStr;

    private void setPrevEventLatestTime(final PTDate beginTime, final PTDate plannedBeginTime) {
        prevEventLatestTime = beginTime;
        if (plannedBeginTime != null && plannedBeginTime.after(prevEventLatestTime))
            prevEventLatestTime = plannedBeginTime;
    }

    @SuppressLint("DefaultLocale")
    private boolean setNextEventTimeLeft(
            final Date now,
            final PTDate endTime,
            final boolean delayMissing,
            final PTDate plannedEndTime,
            final int walkMins) {
        boolean retValue = false;
        nextEventEstimatedTime = endTime;
        nextEventEarliestTime = endTime;
        if (plannedEndTime != null && plannedEndTime.before(endTime))
            nextEventEarliestTime = plannedEndTime;
        nextEventTimeLeftMs = endTime.getTime() - now.getTime();
        long leftSecs = nextEventTimeLeftMs / 1000;
        final long delaySecs = (plannedEndTime == null) ? 0 : (endTime.getTime() - plannedEndTime.getTime()) / 1000;
        leftSecs += 5;
        boolean isNegative = false;
        if (leftSecs < 0) {
            isNegative = true;
            leftSecs = -leftSecs;
        }
        long value = 0;
        String valueStr = null;
        final String unit;
        String chronoFormat = null;
        String explainStr = null;
        final boolean hourglassVisible;
        if (leftSecs < 70) {
            retValue = true;
            valueStr = NO_TIME_LEFT_VALUE;
            unit = "";
            hourglassVisible = false;
        } else {
            hourglassVisible = true;
            final long leftMins = leftSecs / 60;
            if (leftMins < 60) {
                value = leftMins;
                unit = "min";
                final long delayMins = delaySecs / 60;
                if (delayMins != 0)
                    explainStr = String.format("(%d%+d)", leftMins - delayMins, delayMins);
                if (leftMins >= 10)
                    chronoFormat = "%1$.2s";
            } else {
                final long leftHours = leftMins / 60;
                if (leftHours < 3) {
                    valueStr = String.format("%d:%02d", leftHours, leftMins - leftHours * 60);
                    unit = "h";
                    chronoFormat = "%1$.4s";
                } else if (leftHours < 24) {
                    value = leftHours;
                    unit = "h";
                } else {
                    value = (leftHours + 12) / 24;
                    unit = "d";
                }
            }
        }
        if (valueStr == null)
            valueStr = "" + value;
        if (isNegative)
            valueStr = "-" + valueStr;

        if (explainStr == null && delayMissing)
            explainStr = Application.getInstance().getString(R.string.trip_details_delay_missing);

        nextEventTimeLeftValue = valueStr;
        nextEventTimeLeftUnit = unit;
        nextEventTimeLeftChronometerFormat = chronoFormat;
        nextEventTimeLeftCritical = leftSecs - walkMins * 60L < 60;
        nextEventTimeHourglassVisible = hourglassVisible;
        nextEventTimeLeftExplainStr = explainStr;

        return retValue;
    }

    public String nextEventTargetName;

    private void setNextEventTarget(final String name) {
        nextEventTargetName = Formats.makeBreakableStationName(name);
    }

    public boolean nextEventPositionsAvailable;
    public Stop nextEventArrivalStop;
    public Location nextEventSimulatedArrivalLocation;
    public Date nextEventSimulatedArrivalTime;
    public LegContainer nextEventSimulatedPublicLegContainer;
    public Stop nextEventDepartureStop;
    public boolean nextEventStopChange;
    public String nextEventArrivalPosName;
    public boolean nextEventArrivalPosChanged;
    public String nextEventDeparturePosName;
    public boolean nextEventDeparturePosChanged;

    private void setNextEventPositions(
            final Stop arrStop, final Position arrPos, final boolean arrChanged,
            final Stop depStop, final Position depPos, final boolean depChanged,
            final Location simulatedArrivalLocation, final Date simulatedArrivalTime,
            final LegContainer simulatedPubliclegC) {
        nextEventArrivalStop = arrStop;
        nextEventDepartureStop = depStop;
        nextEventStopChange = (arrStop != null && depStop != null) && !arrStop.location.id.equals(depStop.location.id);
        nextEventPositionsAvailable = arrPos != null || depPos != null;
        nextEventArrivalPosName = arrPos != null ? Formats.makeBreakableStationName(arrPos.toString()) : null;
        nextEventArrivalPosChanged = arrChanged;
        nextEventDeparturePosName = depPos != null ? Formats.makeBreakableStationName(depPos.toString()) : null;
        nextEventDeparturePosChanged = depChanged;
        nextEventSimulatedArrivalLocation = simulatedArrivalLocation;
        nextEventSimulatedArrivalTime = simulatedArrivalTime;
        nextEventSimulatedPublicLegContainer = simulatedPubliclegC;
    }

    public Line nextEventTransportLine;
    public String nextEventTransportDestinationName;

    private void setNextEventTransport(final Trip.Public leg) {
        if (leg == null || leg.line == null) {
            nextEventTransportLine = null;
            nextEventTransportDestinationName = null;
        } else {
            nextEventTransportLine = leg.line;
            final Destination destination = leg.destination;
            nextEventTransportDestinationName = destination == null ? null :
                    Formats.makeBreakableStationName(
                            Formats.fullLocationNameIfDifferentPlace(destination.location, leg.departure));
        }
    }

    public boolean nextEventChangeOverAvailable;
    public boolean nextEventTransferAvailable;
    public String nextEventTransferLeftTimeValue;
    public String nextEventTransferLeftTimeFromNowValue;
    public boolean nextEventTransferLeftTimeCritical;
    public boolean nextEventTransferLeftTimeExtremelyCritical;
    public String nextEventTransferExplain;
    public boolean nextEventTransferWalkAvailable;
    public String nextEventTransferWalkTimeValue;
    public int nextEventTransferIconId;

    private void setNextEventTransferTimes(final LegContainer walkLegC, final boolean forWalkLeg, final Date now) {
        if (walkLegC == null) {
            nextEventChangeOverAvailable = false;
            return;
        }

        nextEventChangeOverAvailable = true;

        final Trip.Individual individualLeg = walkLegC.individualLeg;
        final int walkMins = individualLeg != null ? individualLeg.min : 0;

        final boolean isSamePlatform;
        if (!forWalkLeg && walkLegC.transferFrom != null && walkLegC.transferTo != null) {
            nextEventTransferAvailable = true;
            final Stop arrivalStop = walkLegC.transferFrom.publicLeg.arrivalStop;
            final Stop departureStop = walkLegC.transferTo.publicLeg.departureStop;
            isSamePlatform = walkMins == 0 && Stop.isSamePlatform(arrivalStop, departureStop);
            final PTDate arrTime = arrivalStop.getArrivalTime();
            final PTDate depTime = departureStop.getDepartureTime();
            final long leftMins = (depTime.getTime() - arrTime.getTime()) / 60000 - 1;
            nextEventTransferLeftTimeValue = Long.toString(leftMins);
            final long leftWaitMins = leftMins - walkMins;
            nextEventTransferLeftTimeCritical = leftWaitMins < TRANSFER_CRITICAL_MINUTES;
            nextEventTransferLeftTimeExtremelyCritical = leftWaitMins <= 0;

            final long leftMinsFromNow = (depTime.getTime() - now.getTime()) / 60000;
            if (leftMinsFromNow <= 15)
                nextEventTransferLeftTimeFromNowValue = Long.toString(leftMinsFromNow);

            final long arrDelay = (arrTime.getTime() - arrivalStop.plannedArrivalTime.getTime()) / 60000;
            final long depDelay = (depTime.getTime() - departureStop.plannedDepartureTime.getTime()) / 60000;
            if (arrDelay != 0 || depDelay != 0) {
                String explainStr = String.format("(%d", leftMins + arrDelay - depDelay);
                if (arrDelay != 0) explainStr += String.format("%+d", -arrDelay);
                if (depDelay != 0) explainStr += String.format("%+d", depDelay);
                explainStr += ")";
                nextEventTransferExplain = explainStr;
            } else {
                nextEventTransferExplain = null;
            }
        } else {
            nextEventTransferAvailable = false;
            isSamePlatform = false;
        }

        int iconId;
        if (walkMins > 0) {
            nextEventTransferWalkAvailable = true;
            nextEventTransferWalkTimeValue = Integer.toString(walkMins);
            if (individualLeg == null) {
                iconId = R.drawable.ic_directions_walk_grey600_24dp;
            } else switch (individualLeg.type) {
                case BIKE:
                    iconId = R.drawable.ic_directions_bike_grey600_24dp;
                    break;
                case CAR:
                    iconId = R.drawable.ic_local_taxi_grey600_24dp;
                    break;
                case TRANSFER:
                    if (individualLeg.distance > Application.getInstance().prefsGetMaxWalkDistance())
                        iconId = R.drawable.ic_local_taxi_grey600_24dp;
                    else
                        iconId = R.drawable.ic_directions_walk_grey600_24dp;
                    break;
                case WALK:
                default:
                    iconId = R.drawable.ic_directions_walk_grey600_24dp;
                    break;
            }
        } else {
            nextEventTransferWalkAvailable = false;
            nextEventTransferWalkTimeValue = null;
            iconId = R.drawable.ic_directions_walk_grey600_24dp;
        }

        if (iconId == R.drawable.ic_directions_walk_grey600_24dp) {
            if (nextEventTransferLeftTimeExtremelyCritical)
                iconId = R.drawable.ic_directions_walk_sprint_grey600_24dp;
            else if (isSamePlatform)
                iconId = R.drawable.ic_directions_walk_run_grey600_24dp;
            else if (nextEventTransferLeftTimeCritical)
                iconId = R.drawable.ic_directions_walk_run_grey600_24dp;
        }
        nextEventTransferIconId = iconId;
    }

    public String nextEventDepartureName;

    private void setNextEventDeparture(final String name) {
        nextEventDepartureName = Formats.makeBreakableStationName(name);
    }

    public String nextPublicLegDurationTimeValue;

    public void setNextPublicLegDuration(final PTDate begin, final PTDate end) {
        this.nextPublicLegDurationTimeValue = Long.toString((end.getTime() - begin.getTime()) / 60000);
    }

    public interface DepartureDelayEstimator {
        long getDepartureDelay(long plannedArrivalTime, long plannedDepartureTime, long arrivalDelay);
    }

    public interface StationRadiusProvider {
        double getStationRadiusInMeters();
    }

    public static class BasicInfoSupplier implements
            DepartureDelayEstimator, StationRadiusProvider {
        final long minStopDuration;
        final long maxShortStopDuration;
        final long minDelayInterval;
        final double stationRadius;

        public BasicInfoSupplier(
                final long minStopDuration,
                final long maxShortStopDuration,
                final long maxEarlierInterval,
                final double stationRadius) {
            this.minStopDuration = minStopDuration * 1000;
            this.maxShortStopDuration = maxShortStopDuration * 1000;
            this.minDelayInterval = -(maxEarlierInterval * 1000);
            this.stationRadius = stationRadius;
        }

        @Override
        public double getStationRadiusInMeters() {
            return stationRadius;
        }

        @Override
        public long getDepartureDelay(final long plannedArrivalTime, final long plannedDepartureTime, final long arrivalDelay) {
            final long plannedStopDuration = plannedDepartureTime - plannedArrivalTime;
            final long minPlannedStopDuration = Math.max(plannedStopDuration, minStopDuration);
            if (arrivalDelay < 0) {
                // too early
                if (plannedStopDuration <= 60000) {
                    // cannot wait at stop: keep delay
                    // can consume the delay by regular stop
                    final long departureDelay = arrivalDelay + minStopDuration;
                    if (departureDelay > 0) {
                        return 0;
                    }
                    return departureDelay;
                }
                // can wait at the stop
                final long departureDelay = arrivalDelay + minPlannedStopDuration;
                if (departureDelay < 0) {
                    // very early: depart on time
                    return 0;
                }
                return departureDelay;
            }
            // delayed
            if (plannedStopDuration <= 60000) {
                // cannot wait at stop: keep delay
                return arrivalDelay;
            }
            // consume the delay
            final long shortenedStopDuration = plannedStopDuration < minStopDuration ? minStopDuration
                    : (plannedStopDuration + minStopDuration) / 2;
            final long earliestDepartureTime = plannedArrivalTime + arrivalDelay + shortenedStopDuration;
            final long departureDelay = earliestDepartureTime - plannedDepartureTime;
            if (departureDelay < 0) {
                // can depart on time
                return 0;
            }
            return departureDelay;
        }
    }

    private static final Map<Product, BasicInfoSupplier> productInfoSuppliers;
    static {
        productInfoSuppliers = new HashMap<>();
        productInfoSuppliers.put(Product.HIGH_SPEED_TRAIN, new BasicInfoSupplier(
                2 * 60, 4 * 60, 0, 500));
        productInfoSuppliers.put(Product.REGIONAL_TRAIN, new BasicInfoSupplier(
                90, 3 * 60, 0, 500));
        productInfoSuppliers.put(Product.SUBURBAN_TRAIN, new BasicInfoSupplier(
                30, 2 * 60, 0, 500));
        productInfoSuppliers.put(Product.SUBWAY, new BasicInfoSupplier(
                30, 60, 0, 200));
        productInfoSuppliers.put(Product.TRAM, new BasicInfoSupplier(
                20, 2 * 60, 60, 100));
        productInfoSuppliers.put(Product.BUS, new BasicInfoSupplier(
                15, 2 * 60, 2 * 60, 100));
        productInfoSuppliers.put(Product.COACH, new BasicInfoSupplier(
                30, 3 * 60, 2 * 60, 150));
        productInfoSuppliers.put(Product.REPLACEMENT_SERVICE, new BasicInfoSupplier(
                15, 2 * 60, 2 * 60, 100));
    }

    public static DepartureDelayEstimator FallbackDepartureDelayEstimator = (plannedArrivalTime, plannedDepartureTime, arrivalDelay) -> {
        return arrivalDelay;
    };

    public static StationRadiusProvider FallbackStationRadiusProvider = () -> 300;

    private static DepartureDelayEstimator getStopDepartureDelayEstimatorForProduct(final Product product) {
        final BasicInfoSupplier supplier = productInfoSuppliers.get(product);
        if (supplier != null)
            return supplier;
        return FallbackDepartureDelayEstimator;
    }
    public static StationRadiusProvider getStationRadiusProviderForProduct(final Product product) {
        final BasicInfoSupplier supplier = productInfoSuppliers.get(product);
        if (supplier != null)
            return supplier;
        return FallbackStationRadiusProvider;
    }
}
