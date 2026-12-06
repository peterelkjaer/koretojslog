package dk.peterelkjaer.koretojslog;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.CarLocation;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.MessageTemplate;
import androidx.car.app.model.Metadata;
import androidx.car.app.model.Place;
import androidx.car.app.model.PlaceListMapTemplate;
import androidx.car.app.model.PlaceMarker;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;

/** Demonstrates destination handoff with fixed, clearly labelled test points, not fuel data. */
final class FuelStopScreen extends Screen {
    private static final TestPoint[] TEST_POINTS = {
        new TestPoint("A", R.string.car_fuel_test_a, 56.1481, 9.2811),
        new TestPoint("B", R.string.car_fuel_test_b, 56.1391, 9.1548)
    };

    FuelStopScreen(@NonNull CarContext context) {
        super(context);
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        ItemList.Builder places = new ItemList.Builder();
        for (TestPoint point : TEST_POINTS) {
            Place place = new Place.Builder(CarLocation.create(point.lat, point.lon))
                .setMarker(new PlaceMarker.Builder().setLabel(point.label).build())
                .build();
            places.addItem(new Row.Builder()
                .setTitle(getCarContext().getString(point.title))
                .addText(getCarContext().getString(R.string.car_fuel_test_subtitle))
                .setMetadata(new Metadata.Builder().setPlace(place).build())
                // A details row does not need a DistanceSpan or current location.
                .setBrowsable(true)
                .setOnClickListener(() -> getScreenManager().push(new HandoffScreen(getCarContext(), point)))
                .build());
        }

        return new PlaceListMapTemplate.Builder()
            .setHeaderAction(Action.APP_ICON)
            .setTitle(getCarContext().getString(R.string.car_fuel_title))
            .setItemList(places.build())
            .build();
    }

    private static final class HandoffScreen extends Screen {
        private final TestPoint point;

        HandoffScreen(CarContext context, TestPoint point) {
            super(context);
            this.point = point;
        }

        @NonNull
        @Override
        public Template onGetTemplate() {
            return new MessageTemplate.Builder(getCarContext().getString(R.string.car_fuel_handoff_message))
                .setTitle(getCarContext().getString(point.title))
                .setHeaderAction(Action.BACK)
                .addAction(new Action.Builder()
                    .setTitle(getCarContext().getString(R.string.car_fuel_handoff_action))
                    .setOnClickListener(this::launchNavigator)
                    .build())
                .build();
        }

        private void launchNavigator() {
            Uri destination = Uri.parse("geo:" + point.lat + "," + point.lon);
            try {
                getCarContext().startCarApp(new Intent(CarContext.ACTION_NAVIGATE, destination));
            } catch (ActivityNotFoundException | IllegalStateException | SecurityException ex) {
                CarToast.makeText(getCarContext(),
                    getCarContext().getString(R.string.car_fuel_handoff_unavailable),
                    CarToast.LENGTH_LONG).show();
            }
        }
    }

    private static final class TestPoint {
        final String label;
        final int title;
        final double lat;
        final double lon;

        TestPoint(String label, int title, double lat, double lon) {
            this.label = label;
            this.title = title;
            this.lat = lat;
            this.lon = lon;
        }
    }
}
