import { registerRootComponent } from "expo";
import "./src/background"; // OFF-01: defines the background sync task before anything renders
import App from "./App";
registerRootComponent(App);
