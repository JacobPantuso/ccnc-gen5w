package com.example.garage;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;

/** One button that opens and closes the pretend door. */
public final class MainActivity extends Activity {
    private Button button;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        button = new Button(this);
        button.setTextSize(40);
        button.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            new Thread(new Runnable() { @Override public void run() {
                Garage.setOpen(getApplicationContext(), !Garage.open(getApplicationContext()));
                runOnUiThread(new Runnable() { @Override public void run() { show(); } });
            } }).start();
        } });
        setContentView(button);
    }

    @Override protected void onResume() { super.onResume(); show(); }

    private void show() { button.setText(Garage.open(this) ? "Close Garage" : "Open Garage"); }
}
